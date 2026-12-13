package org.jusapps.jusms.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import org.jusapps.jusms.classify.LinkSafety
import org.jusapps.jusms.classify.RuleClassifier
import org.jusapps.jusms.data.Contacts
import org.jusapps.jusms.search.ConversationPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A link someone tapped, with what is known about who sent it. */
/** [body]: the message the link came in, for the model's second opinion. */
data class LinkRequest(val url: String, val address: String?, val category: String?, val mine: Boolean = false, val body: String? = null)

/** Opens a link through the safety check. Provided by [LinkGuardHost]. */
val LocalOpenLink = staticCompositionLocalOf<(LinkRequest) -> Unit> { { } }

/**
 * Every web link in the app opens through here. It shows where the link
 * really goes and any warning signs before anything leaves the app.
 */
@Composable
fun LinkGuardHost(content: @Composable () -> Unit) {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<LinkRequest?>(null) }
    CompositionLocalProvider(LocalOpenLink provides { pending = it }) { content() }
    pending?.let { req -> LinkCheckDialog(req, onDismiss = { pending = null }, onOpen = { url -> pending = null; openInBrowser(context, url) }) }
}

private fun openInBrowser(context: Context, url: String) {
    // BROWSABLE: only apps that agree to open web links from untrusted sources.
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
    try { context.startActivity(intent) } catch (_: ActivityNotFoundException) { }
}

@Composable
private fun LinkCheckDialog(req: LinkRequest, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val verdict by produceState<LinkSafety.Verdict?>(null, req) {
        value = withContext(Dispatchers.IO) {
            val address = req.address
            val contact = req.mine || (address != null && Contacts.isContact(context, address))
            val business = address != null && RuleClassifier.isBusinessSender(address)
            LinkSafety.check(req.url, contact, business, filedAsSpam = req.category == "Spam")
        }
    }
    val v = verdict ?: return
    // Clean links from people you know: open straight away when the user has turned the check off.
    val confirm = remember { ConversationPrefs.confirmLinks(context) }
    if (v.level == LinkSafety.Level.Ok && !confirm) {
        androidx.compose.runtime.LaunchedEffect(v) { onOpen(v.url) }
        return
    }

    // The on-device model reads the whole message too, when there is one.
    // Its "suspicious" is shown as a hint; its "safe" is never shown as proof.
    val askModel = remember(req) { !req.mine && req.body != null && org.jusapps.jusms.llm.Assist.available(context) }
    var modelChecking by remember(req) { mutableStateOf(askModel && v.level != LinkSafety.Level.Blocked) }
    val modelVerdict by produceState<org.jusapps.jusms.llm.Assist.Verdict?>(null, req, v.level) {
        if (!modelChecking) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching { org.jusapps.jusms.llm.Assist.checkLink(context, req.address.orEmpty(), req.body!!, v.url) }.getOrNull()
        }
        modelChecking = false
    }

    val colors = MaterialTheme.colorScheme
    var accepted by remember(v) { mutableStateOf(false) }
    val danger = v.level == LinkSafety.Level.Danger
    val (icon, tint, title) = when (v.level) {
        LinkSafety.Level.Ok -> Triple(Icons.Outlined.Public, colors.primary, "Open this link?")
        LinkSafety.Level.Caution -> Triple(Icons.Outlined.Info, AppTheme.colors.warning, "Check this link first")
        LinkSafety.Level.Danger -> Triple(Icons.Outlined.GppMaybe, colors.error, "This link may be a scam")
        LinkSafety.Level.Blocked -> Triple(Icons.Outlined.Block, colors.error, "This link can't be opened")
    }

    AppDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(icon, null, tint = tint) },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.m)) {
                if (v.host.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.hair)) {
                        Text("Opens the website", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        // The site name in bold: "secure-login.sbi.co.in.example.xyz" shows "example.xyz" as what matters.
                        Text(
                            buildAnnotatedString {
                                append(v.host.removeSuffix(v.site))
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = colors.onSurface)) { append(v.site) }
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal),
                            color = colors.onSurfaceVariant,
                        )
                        v.hostUnicode?.let {
                            Text("Shown in the message as $it", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
                Surface(shape = RoundedCornerShape(10.dp), color = colors.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
                    SelectionContainer {
                        Text(
                            v.url, maxLines = 6, style = MaterialTheme.typography.bodySmall.merge(MonoCode),
                            modifier = Modifier.padding(horizontal = Space.m, vertical = Space.m),
                        )
                    }
                }
                if (v.reasons.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                        v.reasons.forEach { reason ->
                            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
                                Icon(
                                    Icons.Outlined.WarningAmber, null, Modifier.padding(top = Space.hair).size(16.dp),
                                    tint = if (danger || v.level == LinkSafety.Level.Blocked) colors.error else AppTheme.colors.warning,
                                )
                                Text(reason, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                } else {
                    Text(
                        "No warning signs found. Only open it if you expected this link.",
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                    )
                }
                if (modelChecking) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
                        androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        Text("On-device AI is reading the message…", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                modelVerdict?.takeIf { it.suspicious }?.let { mv ->
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
                        Icon(Icons.Outlined.AutoAwesome, "On-device AI", Modifier.padding(top = Space.hair).size(16.dp), tint = colors.error)
                        Text("Reads like a scam: ${mv.reason.replaceFirstChar { it.lowercase() }}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (danger) {
                    Text(
                        "Never enter passwords, card details or OTPs on a page you reached from a message.",
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                    )
                    // A deliberate second step: opening a risky link should never be one quick tap.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Checkbox(accepted, { accepted = it })
                        Text("I trust this link and understand the risk", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            if (v.level != LinkSafety.Level.Blocked) {
                ConfirmButton(onClick = { onOpen(v.url) }, enabled = !danger || accepted, destructive = danger) {
                    Text(if (danger) "Open anyway" else "Open")
                }
            }
        },
        dismissButton = {
            Row {
                IconButton(onClick = { copyText(context, "Link", v.url); onDismiss() }) { Icon(Icons.Outlined.ContentCopy, "Copy link") }
                TextButton(onClick = onDismiss) { Text(if (v.level == LinkSafety.Level.Blocked) "Close" else "Cancel") }
            }
        },
    )
}
