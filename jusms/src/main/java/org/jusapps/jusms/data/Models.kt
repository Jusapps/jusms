package org.jusapps.jusms.data

import android.net.Uri

enum class MessageKind(val key: String) {
    SMS("sms"), MMS("mms");

    companion object {
        fun of(key: String) = if (key == "mms") MMS else SMS
    }
}

enum class DeliveryState { RECEIVED, SENDING, SENT, DELIVERED, FAILED }

/** A conversation thread, exactly as the phone's message store groups it. */
data class Conversation(
    val threadId: Long,
    val addresses: List<String>,
    val title: String,
    val snippet: String,
    val date: Long,
    val unread: Boolean,
    val messageCount: Int,
    /** Received messages not yet read (counted from the messages, not the thread's flag). */
    val unreadCount: Int = 0,
    /** Category of the newest received message, if categorised yet. */
    val category: String? = null,
    /** Every category any message in the thread has. */
    val categories: Set<String> = emptySet(),
    /** A person (a contact, or a phone number) rather than a business sender. */
    val person: Boolean = false,
    /** Every thread this inbox row stands for: one, or several merged by sender. */
    val threadIds: List<Long> = listOf(threadId),
    /** Set when several senders' threads are merged: "s:JIONET" (one sender) or "g:Jio" (a named group). */
    val groupKey: String? = null,
    /** Distinct sender keys merged into this row. */
    val senderCount: Int = 1,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    /** Every sender in it is blocked. */
    val blocked: Boolean = false,
) {
    /** Stable id of the inbox row, for pins and archive. */
    val key: String get() = groupKey ?: "t:$threadId"
    /** A group conversation with several people (not merged senders). */
    val isGroup: Boolean get() = groupKey == null && addresses.size > 1
    val merged: Boolean get() = groupKey != null
}

data class Message(
    val kind: MessageKind,
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val outgoing: Boolean,
    val state: DeliveryState,
    val read: Boolean,
    val images: List<Uri> = emptyList(),
    /** The SIM it came in on or went out from (-1 unknown). */
    val subId: Int = -1,
    val category: String? = null,
    val categorySource: String? = null,
)

/** One message's category as stored, keyed by the provider's message id. */
data class Classification(
    val kind: MessageKind,
    val msgId: Long,
    val threadId: Long,
    val category: String,
    val source: String,
    val confidence: Float,
)

data class Category(
    val name: String,
    val description: String,
    val builtin: Boolean,
    val notify: Boolean,
    val sort: Int,
    /** The colour the user gave it (see AppColors.categoryTones); null: none. */
    val color: Int? = null,
    /** Under "All": its label on inbox rows. Personal is off by default (people's rows are). */
    val showLabel: Boolean = name != PERSONAL,
    /** Under "All": its colour around its inbox rows (needs a [color]). */
    val showBorder: Boolean = name != PERSONAL,
) {
    companion object { const val PERSONAL = "Personal" }
}

data class SenderRule(val address: String, val category: String)
