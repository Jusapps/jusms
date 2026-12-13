package org.jusapps.jusms.sms

import android.content.Context
import org.jusapps.jusms.classify.Snippet

/**
 * Which buttons a message notification gets. Android shows at most three.
 *
 * Smart (the default) picks them per message: a code, ID or link gets a
 * copy button, people get Reply, spam gets Delete first. Custom uses the
 * user's own list, in their order, skipping any that don't apply (no Copy
 * when there's nothing to copy, no Reply to a business sender ID).
 */
object NotificationActions {
    enum class Action(val title: String) {
        COPY("Copy"),
        REPLY("Reply"),
        MARK_READ("Mark as read"),
        DELETE("Delete"),
    }

    const val MAX = 3
    private const val PREFS = "notification_actions"

    fun smart(context: Context) = prefs(context).getBoolean("smart", true)

    /** The custom list, in order. */
    fun custom(context: Context): List<Action> =
        prefs(context).getString("custom", null)
            ?.split(',')?.mapNotNull { n -> Action.entries.firstOrNull { it.name == n } }
            ?: listOf(Action.COPY, Action.MARK_READ, Action.DELETE)

    /** Copying also marks the conversation read and clears the notification. */
    fun copyClears(context: Context) = prefs(context).getBoolean("copy_clears", true)

    fun setSmart(context: Context, on: Boolean) = prefs(context).edit().putBoolean("smart", on).apply()
    fun setCustom(context: Context, actions: List<Action>) =
        prefs(context).edit().putString("custom", actions.take(MAX).joinToString(",") { it.name }).apply()
    fun setCopyClears(context: Context, on: Boolean) = prefs(context).edit().putBoolean("copy_clears", on).apply()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * The buttons for one notification. [copy] is the most useful thing to
     * copy from the latest message, if any; [canReply] is false for
     * business sender IDs, which can't receive texts; [canWrite] is false
     * when this isn't the default SMS app (no reply or delete then).
     */
    fun choose(
        smart: Boolean,
        custom: List<Action>,
        category: String?,
        person: Boolean,
        copy: Snippet?,
        canReply: Boolean,
        canWrite: Boolean,
    ): List<Action> {
        val wanted = if (!smart) custom else when {
            category == "Spam" -> listOf(Action.DELETE, Action.MARK_READ)
            person -> listOf(Action.REPLY, Action.COPY, Action.MARK_READ, Action.DELETE)
            else -> listOf(Action.COPY, Action.MARK_READ, Action.DELETE)
        }
        return wanted.distinct().filter {
            when (it) {
                Action.COPY -> copy != null
                Action.REPLY -> canWrite && canReply
                Action.DELETE -> canWrite
                Action.MARK_READ -> true
            }
        }.take(MAX)
    }

    /** The button text for copying [s]: "Copy 482913", "Copy PNR", "Copy link". */
    fun copyLabel(s: Snippet): String = when (s.kind) {
        Snippet.Kind.CODE -> "Copy ${s.value}"
        Snippet.Kind.LINK -> "Copy link"
        Snippet.Kind.COUPON -> "Copy coupon"
        Snippet.Kind.REFERENCE -> "Copy " + when (s.label) {
            "Order" -> "order no."
            "Tracking" -> "tracking no."
            "PNR" -> "PNR"
            "Booking" -> "booking ref"
            "Ticket" -> "ticket no."
            "Invoice" -> "invoice no."
            "Policy" -> "policy no."
            "Customer" -> "customer ID"
            else -> "reference"
        }
    }
}
