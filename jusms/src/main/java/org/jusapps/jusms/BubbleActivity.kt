package org.jusapps.jusms

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import org.jusapps.jusms.sms.Notifier
import org.jusapps.jusms.ui.AppViewModel
import org.jusapps.jusms.ui.ConversationScreen
import org.jusapps.jusms.ui.LinkGuardHost
import org.jusapps.jusms.ui.JusmsTheme

/**
 * One conversation in a floating bubble (when the user turns bubbles on
 * for that chat in Android's settings). Just the conversation screen.
 */
class BubbleActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val threadId = intent.getLongExtra(Notifier.EXTRA_THREAD_ID, -1)
        if (threadId <= 0) { finish(); return }
        setContent {
            JusmsTheme {
                org.jusapps.jusms.ui.CategoryColors(vm) {
                    LinkGuardHost {
                        ConversationScreen(vm = vm, threadId = threadId, initialDraft = "", onBack = { finish() }, focus = null)
                    }
                }
            }
        }
    }
}
