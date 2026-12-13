package org.jusapps.jusms.classify

import android.content.Context
import android.os.BatteryManager
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner

/**
 * When the on-device model may run. Notifications never wait for it: every
 * message is filed and notified by the rules at once, and the model refines
 * the category later.
 *
 * - Charging: any time, in the background too.
 * - On battery: only while the app is on screen, unless the user allows
 *   background runs on battery in Settings.
 */
object Power {
    private const val PREFS = "power"
    private const val KEY_BATTERY_BACKGROUND = "ai_background_on_battery"

    @Volatile
    var appVisible = false
        private set

    fun watchApp(context: Context) {
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                appVisible = true
                ClassifyWorker.enqueue(context)
            }

            override fun onStop(owner: LifecycleOwner) {
                appVisible = false
            }
        })
    }

    fun isCharging(context: Context): Boolean =
        context.getSystemService(BatteryManager::class.java)?.isCharging == true

    fun backgroundOnBattery(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_BATTERY_BACKGROUND, false)

    fun setBackgroundOnBattery(context: Context, on: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_BATTERY_BACKGROUND, on).apply()

    /** May the model run right now? */
    fun aiAllowed(context: Context) = appVisible || isCharging(context) || backgroundOnBattery(context)
}
