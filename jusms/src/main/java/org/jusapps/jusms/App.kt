package org.jusapps.jusms

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import org.jusapps.jusms.classify.MaintenanceWorker
import org.jusapps.jusms.classify.Power
import org.jusapps.jusms.llm.ModelManager
import org.jusapps.jusms.update.Updates

class App : Application() {
    companion object {
        const val CHANNEL_MESSAGES = "messages"
        const val CHANNEL_QUIET = "quiet"
        const val CHANNEL_WORK = "work"
        const val CHANNEL_REMINDERS = "reminders"
        const val CHANNEL_UPDATES = "updates"
    }

    override fun onCreate() {
        super.onCreate()
        ModelManager.init(this)
        Power.watchApp(this)
        MaintenanceWorker.schedule(this)
        Updates.schedule(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_MESSAGES, "Messages", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Messages in categories set to notify"
                },
                NotificationChannel(CHANNEL_QUIET, "Quiet messages", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Promotions, spam and other categories set to stay quiet"
                },
                NotificationChannel(CHANNEL_WORK, "Background work", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Model downloads and categorising progress"
                },
                NotificationChannel(CHANNEL_REMINDERS, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Bills coming due, and reminders you set on messages"
                },
                NotificationChannel(CHANNEL_UPDATES, "App updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "A new version of Jusms is out"
                },
            )
        )
    }
}
