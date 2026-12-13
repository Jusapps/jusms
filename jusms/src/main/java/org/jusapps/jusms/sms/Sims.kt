package org.jusapps.jusms.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat

/** The phone's active SIMs (physical or eSIM), for choosing which one sends. */
object Sims {
    data class Sim(val id: Int, val slot: Int, val carrier: String) {
        /** "SIM 1 · Jio" */
        val label: String get() = "SIM ${slot + 1}" + if (carrier.isNotBlank()) " · $carrier" else ""
    }

    fun active(context: Context): List<Sim> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val sm = context.getSystemService(SubscriptionManager::class.java) ?: return emptyList()
        val list = runCatching {
            sm.activeSubscriptionInfoList.orEmpty()
                .map { Sim(it.subscriptionId, it.simSlotIndex, (it.displayName ?: it.carrierName ?: "").toString()) }
                .sortedBy { it.slot }
        }.getOrDefault(emptyList())
        // Remember each SIM's name, so messages keep it after the SIM is removed.
        val prefs = context.getSharedPreferences("sims", Context.MODE_PRIVATE)
        val edit = prefs.edit()
        list.filter { it.carrier.isNotBlank() }.forEach { edit.putString(it.id.toString(), it.carrier) }
        edit.apply()
        return list
    }

    /** A name for every SIM id: active ones, then ones seen before, else "Removed SIM". */
    fun names(context: Context, ids: Collection<Int>): Map<Int, String> {
        val active = active(context).associate { it.id to it.carrier.ifBlank { it.label } }
        val prefs = context.getSharedPreferences("sims", Context.MODE_PRIVATE)
        return ids.associateWith { id -> active[id] ?: prefs.getString(id.toString(), null) ?: "Removed SIM" }
    }
}
