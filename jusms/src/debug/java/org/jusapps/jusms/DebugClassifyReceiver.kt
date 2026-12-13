package org.jusapps.jusms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import org.jusapps.jusms.classify.AiClassifier
import org.jusapps.jusms.classify.RuleClassifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Debug builds only: categorise a made-up message from adb, with the rules
 * and the active model, and log the result.
 *
 *   adb shell am broadcast -n org.jusapps.jusms/.DebugClassifyReceiver \
 *     --es sender AX-HDFCBK --es body "..." --es expected Transactions
 */
class DebugClassifyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val sender = intent.getStringExtra("sender").orEmpty()
        val body = intent.getStringExtra("body").orEmpty()
        val expected = intent.getStringExtra("expected").orEmpty()
        val contact = intent.getBooleanExtra("contact", false)
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val rules = RuleClassifier.classify(sender, body, contact, false)
                val ai = AiClassifier.tryMessage(context, sender, body)
                Log.i("DebugClassify", "RESULT|$expected|${rules.category}|${(rules.confidence * 100).toInt()}|${ai?.category}|${ai?.millis}|$sender")
            } finally {
                pending.finish()
            }
        }
    }
}
