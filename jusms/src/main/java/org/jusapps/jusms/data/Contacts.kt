package org.jusapps.jusms.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import java.util.concurrent.ConcurrentHashMap

/** Phone-number-to-contact-name lookups, cached for the process. */
object Contacts {
    private val cache = ConcurrentHashMap<String, String>()
    private const val NONE = "\u0000"

    fun canRead(context: Context) = ContextCompat.checkSelfPermission(
        context, Manifest.permission.READ_CONTACTS
    ) == PackageManager.PERMISSION_GRANTED

    /** The contact's display name, or null if [address] isn't a contact. */
    fun name(context: Context, address: String): String? {
        if (address.isBlank() || !looksLikePhoneNumber(address)) return null
        cache[address]?.let { return if (it == NONE) null else it }
        if (!canRead(context)) return null
        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address)
        )
        val name = runCatching {
            context.contentResolver.query(
                uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
        cache[address] = name ?: NONE
        return name
    }

    fun isContact(context: Context, address: String) = name(context, address) != null

    fun clearCache() = cache.clear()

    fun looksLikePhoneNumber(address: String): Boolean {
        val digits = address.count { it.isDigit() }
        return digits >= 7 && address.all { it.isDigit() || it in "+-() " }
    }
}
