package org.jusapps.jusms.classify

import android.content.Context
import org.jusapps.jusms.data.Category
import org.jusapps.jusms.data.CategoryStore
import org.jusapps.jusms.data.Contacts
import org.jusapps.jusms.llm.LlamaEngine
import org.jusapps.jusms.llm.ModelManager
import org.jusapps.jusms.llm.ModelFile

/**
 * Asks the on-device model for a message's category. The reply is held to
 * the category names by a GBNF grammar, so even a small model can only
 * answer with one of them; the prompt carries each category's description
 * and the user's recent corrections as examples.
 */
object AiClassifier {
    private const val MAX_BODY_CHARS = 900
    private const val EXAMPLES = 6

    data class Result(val category: String?, val millis: Long, val raw: String?)

    /**
     * Worked examples from around the world, one or more per category.
     * Cheap: the system prompt is evaluated once and cached. Kept distinct
     * from the test set (GlobalSamples) so tests stay honest.
     */
    private val builtinExamples = listOf(
        Triple("MSFT (business)", "Your verification code is 739201. It expires in 5 minutes.", "OTP"),
        Triple("JD-SBICRD (business)", "Rs.1,250.00 spent on your SBI Credit Card ending 4411 at FLIPKART on 03/12.", "Transactions"),
        Triple("BANCOESTADO (business)", "Pago recibido: \$ 3.200 de JUAN PEREZ en tu cuenta.", "Transactions"),
        Triple("LCL (business)", "Retrait de 60,00 EUR effectué au DAB le 02/12. Solde: 420,15 EUR", "Transactions"),
        Triple("ENBD (business)", "تم إيداع 1,500.00 درهم في حسابك", "Transactions"),
        Triple("BESCOM (business)", "Your electricity bill of Rs 1,840 is due on 12 Dec. Pay via the app.", "Bills"),
        Triple("MYNTRA (business)", "Your order #40221 has been shipped and will arrive Thursday.", "Deliveries"),
        Triple("MERCADOLIVRE (business)", "Seu pedido saiu para entrega.", "Deliveries"),
        Triple("NIKE (business)", "Mega sale this weekend: buy 1 get 1 free on all shoes! Txt STOP to 88000 to opt out", "Promotions"),
        Triple("+447911123456 (unknown number)", "Royal Mail: Your parcel has a £1.45 unpaid shipping fee. Pay now at royalmail-fee.info", "Spam"),
        Triple("+15551234567 (unknown number)", "Your bank account will be suspended today. Verify your details at secure-bank-login.co", "Spam"),
        Triple("+18005550199 (unknown number)", "Congratulations! You have won a \$1000 gift card. Claim: gift-claim.cc", "Spam"),
        Triple("+61400111222 (unknown number)", "Mom, my phone broke, this is my new number. Need some money urgently", "Spam"),
        Triple("+15551230000 (saved contact)", "Can you pick up milk on your way back?", "Personal"),
        Triple("+5215512345678 (unknown number)", "Llegué bien, te llamo luego", "Personal"),
        Triple("GOOGLE (business)", "Your password was changed on 03 Dec. If this wasn't you, contact support.", "Updates"),
        Triple("VM-ITDEPT-G (business)", "Your Aadhaar has been successfully linked with your PAN.", "Updates"),
    )

    fun systemPrompt(categories: List<Category>, examples: List<Triple<String, String, String>>): String = buildString {
        appendLine("You sort SMS text messages into categories. Read the message and answer with exactly one category name from this list:")
        categories.forEach { appendLine("- ${it.name}: ${it.description}") }
        appendLine()
        appendLine("How to choose:")
        appendLine("- Messages can be in any language or mix languages; judge by meaning. The category names stay in English.")
        appendLine("- OTP only when the message gives a code to enter.")
        appendLine("- Transactions only when money actually moved; an offer of cashback is Promotions.")
        appendLine("- A message from a person's phone number that reads like a chat is Personal.")
        appendLine("- A link with urgency (parcel on hold, unpaid toll, locked account, prize) from an unknown number is Spam.")
        if (categories.any { !it.builtin }) {
            appendLine("- Prefer a user-defined category (${categories.filter { !it.builtin }.joinToString { it.name }}) whenever it fits.")
        }
        appendLine()
        appendLine("Examples:")
        builtinExamples.forEach { (sender, body, category) ->
            if (categories.any { it.name == category }) {
                appendLine("Sender: $sender | Message: $body => $category")
            }
        }
        if (examples.isNotEmpty()) {
            appendLine()
            appendLine("The user filed these messages themselves; follow their choices for similar ones:")
            examples.forEach { (address, body, category) ->
                appendLine("Sender: $address | Message: ${body.replace('\n', ' ').take(160)} => $category")
            }
        }
        append("Answer with the category name only.")
    }

    fun userPrompt(address: String, body: String, isContact: Boolean): String {
        val kind = when {
            isContact -> "a saved contact"
            address.any { it.isLetter() } -> "a business sender ID"
            RuleClassifier.isBusinessSender(address) -> "a short code"
            else -> "a phone number not in contacts"
        }
        // Hand the model the scam signs the rules found; a small model misses them alone.
        val signs = SpamSignals.analyze(address, body, isContact).reasons
        val warning = if (signs.isEmpty()) "" else "\nScam warning signs: ${signs.joinToString("; ")}"
        return "Sender: $address ($kind)$warning\nMessage:\n${body.take(MAX_BODY_CHARS)}"
    }

    /** GBNF: the answer is exactly one category name. */
    fun grammar(categories: List<Category>): String =
        "root ::= " + categories.joinToString(" | ") { "\"" + it.name.replace("\\", "\\\\").replace("\"", "\\\"") + "\"" }

    suspend fun classify(context: Context, model: ModelFile, address: String, body: String): Result {
        val store = CategoryStore.get(context)
        val categories = store.categories()
        val system = systemPrompt(categories, store.corrections(EXAMPLES))
        val user = userPrompt(address, body, Contacts.isContact(context, address))
        val started = System.currentTimeMillis()
        val raw = LlamaEngine.complete(context, model, system, user, grammar(categories), maxTokens = 12)
        val millis = System.currentTimeMillis() - started
        val answer = raw?.trim()
        val match = categories.firstOrNull { it.name.equals(answer, ignoreCase = true) }
            ?: categories.firstOrNull { answer != null && answer.startsWith(it.name, ignoreCase = true) }
        // A small model calls too many bank texts spam. From a business sender it
        // may say Spam only with the rules' backing (some scam signs; for a
        // registered sender, overwhelming ones); otherwise the rules' answer stays.
        if (match?.name == "Spam" && !spamAllowed(address, body, Contacts.isContact(context, address))) return Result(null, millis, raw)
        return Result(match?.name, millis, raw)
    }

    /** Whether the model's "Spam" for this message may stand. */
    fun spamAllowed(address: String, body: String, isContact: Boolean): Boolean {
        if (!RuleClassifier.isBusinessSender(address)) return true
        val score = SpamSignals.analyze(address, body, isContact).score
        return if (RuleClassifier.isRegisteredSender(address)) score >= 0.9f else score >= 0.3f
    }

    /** For the settings screen's "try a message" box. */
    suspend fun tryMessage(context: Context, address: String, body: String): Result? {
        val model = ModelManager.activeModel(context) ?: return null
        return classify(context, model, address, body)
    }
}
