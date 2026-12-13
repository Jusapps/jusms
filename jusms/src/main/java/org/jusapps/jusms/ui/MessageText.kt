package org.jusapps.jusms.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import org.jusapps.jusms.classify.Snippet
import org.jusapps.jusms.classify.Snippets

/** A part of a message you can act on: a link, number, email, code or ID. */
data class Entity(val kind: Kind, val value: String, val label: String, val start: Int, val end: Int) {
    enum class Kind { Web, Phone, Email, Code, Reference, Coupon }
    val copyOnly get() = kind == Kind.Code || kind == Kind.Reference || kind == Kind.Coupon
}

private val dateLike = Regex("\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}|\\d{1,2}[-/.]\\d{1,2}[-/.]\\d{2,4}|\\d{1,2}:\\d{2}")
// An amount ("304712.13"), not a number to call.
private val amountLike = Regex("^\\d[\\d,]*\\.\\d{1,2}$")
// Words just before an amount or account figure.
private val moneyBefore = Regex("(?i)(inr|rs\\.?|₹|\\$|€|£|usd|eur|limit|bal(ance)?|amt|amount|a/c|acct?)[\\s:.-]*$")

/**
 * The parts of [body] worth acting on. Links, numbers and emails come from
 * Android's Linkify (phone formats of every region); codes and IDs from
 * [Snippets]. [links] false (spam): codes and IDs only.
 */
fun findEntities(body: String, category: String?, links: Boolean): List<Entity> {
    val out = ArrayList<Entity>()
    fun free(s: Int, e: Int) = out.none { s < it.end && it.start < e }
    // Order matters where they overlap: links first, then codes and IDs the
    // text names ("Txn ID 6341…"), and only then bare numbers, which Linkify
    // would otherwise take a long ID for.
    val phones = ArrayList<Entity>()
    if (links) {
        val spannable = android.text.SpannableString(body)
        runCatching {
            android.text.util.Linkify.addLinks(
                spannable,
                android.text.util.Linkify.WEB_URLS or android.text.util.Linkify.EMAIL_ADDRESSES or android.text.util.Linkify.PHONE_NUMBERS,
            )
        }
        spannable.getSpans(0, body.length, android.text.style.URLSpan::class.java).forEach { span ->
            val s = spannable.getSpanStart(span)
            val e = spannable.getSpanEnd(span)
            val shown = body.substring(s, e)
            val url = span.url
            when {
                url.startsWith("tel:") -> {
                    // Short codes, dates and times aren't numbers worth calling.
                    val before = body.substring((s - 16).coerceAtLeast(0), s)
                    if (shown.count { it.isDigit() } >= 8 && !dateLike.containsMatchIn(shown) && !amountLike.matches(shown.trim()) &&
                        !moneyBefore.containsMatchIn(before) && (e >= body.length || body[e] != ':')) phones += Entity(Entity.Kind.Phone, shown.trim(), "Number", s, e)
                }
                url.startsWith("mailto:") -> out += Entity(Entity.Kind.Email, shown, "Email", s, e)
                else -> out += Entity(Entity.Kind.Web, url, "Link", s, e)
            }
        }
    }
    Snippets.find(body, category).filter { it.kind != Snippet.Kind.LINK }.forEach { sn ->
        // Mark every place the value appears that isn't already a link.
        var from = 0
        while (true) {
            val i = body.indexOf(sn.value, from, ignoreCase = true)
            if (i < 0) break
            val e = i + sn.value.length
            if (free(i, e)) out += Entity(
                when (sn.kind) {
                    Snippet.Kind.CODE -> Entity.Kind.Code
                    Snippet.Kind.COUPON -> Entity.Kind.Coupon
                    else -> Entity.Kind.Reference
                },
                sn.value, sn.label, i, e,
            )
            from = e
        }
    }
    phones.forEach { if (free(it.start, it.end)) out += it }
    return out.sortedBy { it.start }
}

/**
 * A message's text. Links are underlined;
 * codes, IDs and coupons have a dashed underline. A tap on a link, number
 * or email opens its actions; a tap on an underlined one copies it at once.
 */
@Composable
fun MessageText(
    body: String,
    entities: List<Entity>,
    color: Color,
    linkColor: Color,
    onWebLink: (String) -> Unit,
    /** Set while messages are being picked: a tap on a link picks instead. */
    onPickTap: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val pickTap by androidx.compose.runtime.rememberUpdatedState(onPickTap)
    val tap = rememberTap()
    var tapAt by remember { mutableStateOf(Offset.Zero) }
    var open by remember { mutableStateOf<Entity?>(null) }
    // A long press selects text; its release mustn't also open a link.
    var pressedAt by remember { mutableStateOf(0L) }
    var wasLong by remember { mutableStateOf(false) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val dotted = entities.filter { it.copyOnly }

    val text: AnnotatedString = remember(body, entities, linkColor) {
        buildAnnotatedString {
            append(body)
            entities.forEach { en ->
                val style = if (en.copyOnly) TextLinkStyles(SpanStyle(fontWeight = FontWeight.SemiBold, color = if (en.kind == Entity.Kind.Code) linkColor else Color.Unspecified))
                else TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
                addLink(
                    LinkAnnotation.Clickable("e${en.start}", style) {
                        if (wasLong) return@Clickable
                        pickTap?.let { it(); return@Clickable }
                        // Underlined (codes, IDs, coupons): a tap copies it, nothing to choose.
                        if (en.copyOnly) {
                            tap.tap()
                            copyText(context, en.label, en.value)
                        } else open = en
                    },
                    en.start, en.end,
                )
            }
        }
    }
    Box {
        // Long-press is the message's (it selects it); a hard press selects text.
        Text(
            text, color = color, style = MaterialTheme.typography.bodyLarge,
            onTextLayout = { layout = it },
            modifier = Modifier
                // Where the finger went down: the actions menu opens there.
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            val c = e.changes.firstOrNull() ?: continue
                            if (e.type == PointerEventType.Press) { tapAt = c.position; pressedAt = c.uptimeMillis; wasLong = false }
                            if (e.type == PointerEventType.Release) wasLong = c.uptimeMillis - pressedAt >= viewConfiguration.longPressTimeoutMillis
                        }
                    }
                }
                .drawBehind {
                    val l = layout ?: return@drawBehind
                    // Dashed, in the link colour: plainly "tap to copy", unlike a link's solid line.
                    val effect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 2.5.dp.toPx()))
                    dotted.forEach { en ->
                        if (en.end > l.layoutInput.text.length) return@forEach
                        val first = l.getLineForOffset(en.start)
                        val last = l.getLineForOffset((en.end - 1).coerceAtLeast(en.start))
                        for (line in first..last) {
                            val x1 = if (line == first) l.getHorizontalPosition(en.start, true) else l.getLineLeft(line)
                            val x2 = if (line == last) l.getHorizontalPosition(en.end, true) else l.getLineRight(line)
                            val y = l.getLineBaseline(line) + 3.dp.toPx()
                            drawLine(
                                linkColor, Offset(minOf(x1, x2), y), Offset(maxOf(x1, x2), y),
                                strokeWidth = 1.75.dp.toPx(), cap = StrokeCap.Butt, pathEffect = effect,
                            )
                        }
                    }
                },
        )
        // The text block is the anchor: the toolbar sits above or below it, not over it.
        Box(Modifier.matchParentSize()) {
            open?.let { en -> FloatingToolbar(entityActions(context, en, onWebLink), onDismiss = { open = null }) }
        }
    }
}

/** What can be done with [en]; the first, named, is the usual one. */
private fun entityActions(context: Context, en: Entity, onWebLink: (String) -> Unit): List<ToolAction> {
    fun start(intent: Intent) = runCatching { context.startActivity(intent) }.onFailure {
        Toast.makeText(context, "No app on this phone can do that", Toast.LENGTH_SHORT).show()
    }
    fun share(text: String) = start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    val actions: List<Triple<ImageVector, String, () -> Unit>> = when (en.kind) {
        Entity.Kind.Web -> listOf(
            Triple(Icons.AutoMirrored.Outlined.OpenInNew, "Open") { onWebLink(en.value) },
            Triple(Icons.Outlined.ContentCopy, "Copy link") { copyText(context, "Link", en.value) },
            Triple(Icons.Outlined.Share, "Share link") { share(en.value) },
        )
        Entity.Kind.Phone -> {
            val digits = en.value.filter { it.isDigit() || it == '+' }
            listOf(
                // The dialer opens with the number filled in; nothing is called until the user taps call there.
                Triple(Icons.Outlined.Call, "Call") { start(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits"))) },
                Triple(Icons.AutoMirrored.Outlined.Message, "Send message") { start(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$digits"))) },
                Triple(Icons.Outlined.ContentCopy, "Copy number") { copyText(context, "Number", digits) },
                Triple(Icons.Outlined.PersonAdd, "Add to contacts") {
                    start(Intent(Intent.ACTION_INSERT).setType(android.provider.ContactsContract.Contacts.CONTENT_TYPE)
                        .putExtra(android.provider.ContactsContract.Intents.Insert.PHONE, digits))
                },
            )
        }
        Entity.Kind.Email -> listOf(
            Triple(Icons.Outlined.Email, "Email") { start(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${en.value}"))) },
            Triple(Icons.Outlined.ContentCopy, "Copy email address") { copyText(context, "Email", en.value) },
        )
        else -> listOf(
            Triple(Icons.Outlined.ContentCopy, "Copy") { copyText(context, en.label, en.value) },
            Triple(Icons.Outlined.Share, "Share") { share(en.value) },
        )
    }
    return actions.mapIndexed { i, (icon, label, run) -> ToolAction(icon, label, labelled = i == 0, run = run) }
}

/**
 * Watches a press for force: Android's deep-press signal where the phone
 * has one, else the finger's contact spreading as it presses harder (most
 * phones have no pressure sensor, but report contact size). Calls [onTap]
 * with where the finger went down on every press, [onHardPress] once when
 * a press turns hard, and [onLongPress] when it's held still; the rest of
 * that press is then consumed, so it isn't also a tap.
 */
fun Modifier.hardPress(onTap: (Offset) -> Unit, onHardPress: () -> Unit, onLongPress: (() -> Unit)? = null): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val down = awaitPointerEvent(PointerEventPass.Initial)
            if (down.type != PointerEventType.Press) continue
            val first = down.changes.firstOrNull() ?: continue
            onTap(first.position)
            val started = first.uptimeMillis
            fun major(e: androidx.compose.ui.input.pointer.PointerEvent): Float =
                e.motionEvent?.takeIf { it.pointerCount == 1 }?.getTouchMajor(0) ?: 0f
            // One measure for the whole press: contact size if the screen
            // reports it, else pressure (only real if the screen senses it).
            val bySize = major(down) > 0f
            fun force(e: androidx.compose.ui.input.pointer.PointerEvent, c: androidx.compose.ui.input.pointer.PointerInputChange): Float =
                if (bySize) major(e) else c.pressure
            var base = force(down, first)
            var hard = false
            var long = false
            val downAt = System.currentTimeMillis()
            while (true) {
                // Held still long enough: a long-press, whatever is under the
                // finger (a link or ID in the text included).
                val left = viewConfiguration.longPressTimeoutMillis - (System.currentTimeMillis() - downAt)
                val e = if (onLongPress != null && !hard && !long && left > 0) {
                    withTimeoutOrNull(left) { awaitPointerEvent(PointerEventPass.Initial) }
                } else awaitPointerEvent(PointerEventPass.Initial)
                if (e == null) {
                    long = true
                    onLongPress?.invoke()
                    continue
                }
                val c = e.changes.firstOrNull { it.id == first.id } ?: break
                if (!hard && !long) {
                    // Moving: a scroll or swipe, not a press.
                    if ((c.position - first.position).getDistance() > viewConfiguration.touchSlop) break
                    val t = c.uptimeMillis - started
                    val f = force(e, c)
                    val deep = android.os.Build.VERSION.SDK_INT >= 29 && e.classification == android.view.MotionEvent.CLASSIFICATION_DEEP_PRESS
                    // The finger settles for the first moment; that's its light touch.
                    if (t <= HardPress.SettleMs) base = maxOf(base, f)
                    else if (deep || (base > 0f && f >= base * HardPress.Ratio && t <= HardPress.WindowMs)) {
                        hard = true
                        onHardPress()
                    }
                }
                // The rest of a hard or long press is spent: no tap, no link.
                if (hard || long) e.changes.forEach { it.consume() }
                if (!c.pressed) break
            }
        }
    }
}

private object HardPress {
    const val SettleMs = 110L
    const val WindowMs = 900L
    const val Ratio = 1.45f
}

/**
 * A message's text with all of it selected, for dragging the handles to
 * just the part wanted (what a hard press opens).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SelectTextSheet(text: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var value by remember(text) {
        mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(0, text.length)))
    }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = Space.l).padding(bottom = Space.l)) {
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = { value = it.copy(text = text) },
                readOnly = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.focusRequester(focus).fillMaxWidth().heightIn(max = 420.dp),
            )
            androidx.compose.runtime.LaunchedEffect(Unit) { focus.requestFocus() }
            val selected = value.selection.let { r -> if (r.collapsed) text else text.substring(r.min, r.max) }
            Row(Modifier.padding(top = Space.m)) {
                IconTip("Copy") {
                    IconButton(onClick = { copyText(context, "Text", selected); onDismiss() }) { Icon(Icons.Outlined.ContentCopy, "Copy") }
                }
                IconTip("Share") {
                    IconButton(onClick = {
                        runCatching {
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, selected), null))
                        }
                        onDismiss()
                    }) { Icon(Icons.Outlined.Share, "Share") }
                }
                IconTip("Select all") {
                    IconButton(onClick = { value = value.copy(selection = androidx.compose.ui.text.TextRange(0, text.length)) }) {
                        Icon(Icons.Outlined.SelectAll, "Select all")
                    }
                }
            }
        }
    }
}
