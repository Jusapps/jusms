package org.jusapps.jusms.sms

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.app.Person
import androidx.core.content.LocusIdCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import org.jusapps.jusms.MainActivity

/**
 * Conversation shortcuts: what makes Android treat a chat's notifications
 * as a conversation (Android 11+). They then go in the Conversations
 * section of the shade, can be marked priority, show the person's avatar,
 * and can open as bubbles; the user decides all that in Android's own
 * settings per chat. Only for people, not business senders.
 */
object ConversationShortcuts {
    fun id(threadId: Long) = "thread_$threadId"
    fun locus(threadId: Long) = LocusIdCompat(id(threadId))

    /** The person, with their letter avatar, for MessagingStyle and the shortcut. */
    fun person(context: Context, address: String, name: String): Person =
        Person.Builder().setName(name).setKey(address).setIcon(letterIcon(name)).build()

    /** Publishes (or refreshes) the chat's shortcut; returns its id. */
    fun publish(context: Context, threadId: Long, person: Person): String {
        val id = id(threadId)
        val open = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .putExtra(Notifier.EXTRA_THREAD_ID, threadId)
        val shortcut = ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(person.name ?: "Conversation")
            .setLongLived(true)
            .setPerson(person)
            .setIcon(person.icon ?: letterIcon(person.name?.toString().orEmpty()))
            .setIntent(open)
            .setLocusId(locus(threadId))
            .setCategories(setOf("android.shortcut.conversation"))
            .build()
        runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, shortcut) }
        return id
    }

    /**
     * Asks the launcher to pin the chat to the home screen (it shows its
     * own confirmation). False if the launcher can't.
     */
    fun pinToHome(context: Context, threadId: Long, address: String, name: String): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
        publish(context, threadId, person(context, address, name))
        val shortcut = ShortcutManagerCompat.getDynamicShortcuts(context).firstOrNull { it.id == id(threadId) } ?: return false
        return runCatching { ShortcutManagerCompat.requestPinShortcut(context, shortcut, null) }.getOrDefault(false)
    }

    /** Removes a deleted chat's shortcut. */
    fun remove(context: Context, threadIds: Collection<Long>) {
        runCatching { ShortcutManagerCompat.removeLongLivedShortcuts(context, threadIds.map { id(it) }) }
    }

    /**
     * The app's letter avatar as an adaptive icon: the first letter on a
     * tone picked from the name, as in the app (fixed tones here: Android
     * draws these outside the app's theme).
     */
    fun letterIcon(name: String): IconCompat {
        val tones = intArrayOf(0xFF3446C2.toInt(), 0xFF545A70.toInt(), 0xFF2F6670.toInt(), 0xFF6B5B95.toInt())
        val size = 216
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(tones[Math.floorMod(name.trim().lowercase().hashCode(), tones.size)])
        val letter = name.trim().firstOrNull { it.isLetter() }?.uppercase() ?: "#"
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = size * 0.34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val y = size / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(letter, size / 2f, y, paint)
        return IconCompat.createWithAdaptiveBitmap(bitmap)
    }
}
