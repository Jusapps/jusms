package org.jusapps.jusms.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import org.jusapps.jusms.data.Conversation
import org.jusapps.jusms.llm.ModelManager
import org.jusapps.jusms.search.QueryExpander
import org.jusapps.jusms.search.SearchHit
import org.jusapps.jusms.search.SearchResult
import org.jusapps.jusms.search.Searcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Search state for the inbox: keyword results first, then with the model's related words. */
class SearchState {
    var result by mutableStateOf<SearchResult?>(null)
    var expanding by mutableStateOf(false)
}

@Composable
fun rememberSearch(query: String, tick: Long): SearchState {
    val context = LocalContext.current
    val state = remember { SearchState() }
    LaunchedEffect(query, tick) {
        if (query.isBlank()) {
            state.result = null
            state.expanding = false
            return@LaunchedEffect
        }
        delay(220) // typing pause
        val first = withContext(Dispatchers.IO) { Searcher.search(context, query) }
        state.result = first
        // Meaning: when there's a model and the words alone may not say it all.
        val q = first.query
        if (ModelManager.activeModel(context) != null && q.words.isNotEmpty() && (q.words.size >= 2 || first.hits.size < 5)) {
            delay(400) // still typing? this effect is cancelled
            state.expanding = true
            try {
                val related = withContext(Dispatchers.IO) { QueryExpander.expand(context, query) }
                if (related.isNotEmpty()) state.result = withContext(Dispatchers.IO) { Searcher.search(context, query, related) }
            } finally {
                state.expanding = false
            }
        }
    }
    return state
}

/** The inbox's list while searching. */
fun LazyListScope.searchResults(
    state: SearchState,
    query: String,
    conversations: List<Conversation>,
    vm: AppViewModel,
    onOpenConversation: (Conversation) -> Unit,
    onOpenHit: (SearchHit, Conversation?) -> Unit,
) {
    val result = state.result
    item(key = "understood") { Understood(result, state.expanding) }
    val names = conversations.filter { c ->
        c.title.contains(query.trim(), true) || c.addresses.any { it.contains(query.trim(), true) }
    }.take(3)
    if (names.isNotEmpty()) {
        item(key = "h-conv") { SectionLabel("Conversations") }
        items(names, key = { "c:" + (it.groupKey ?: it.threadId.toString()) }) { c -> ConversationRow(c, vm) { onOpenConversation(c) } }
    }
    if (result == null) {
        item(key = "wait") {
            Row(Modifier.fillMaxWidth().padding(Space.xl), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator(Modifier.size(24.dp)) }
        }
        return
    }
    if (result.hits.isEmpty()) {
        if (names.isEmpty()) item(key = "none") { EmptyState("No messages match") }
        return
    }
    item(key = "h-msg") { SectionLabel("Messages · ${result.hits.size}${if (result.hits.size >= 200) "+" else ""}") }
    items(result.hits, key = { "m:" + it.key }) { hit ->
        val conv = conversations.firstOrNull { hit.threadId in it.threadIds }
        HitRow(hit, conv) { onOpenHit(hit, conv) }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = Space.l, end = Space.l, top = Space.m, bottom = Space.hair),
    )
}

/** What the query was understood as: filters, corrections, the model's related words. */
@Composable
private fun Understood(result: SearchResult?, expanding: Boolean) {
    if (result == null && !expanding) return
    Column(Modifier.fillMaxWidth().padding(bottom = Space.xs)) {
        val chips = result?.query?.chips.orEmpty()
        if (chips.isNotEmpty()) {
            LazyRow(contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.xs), horizontalArrangement = Arrangement.spacedBy(PillDefaults.Spacing), verticalAlignment = Alignment.CenterVertically) {
                item {
                    Icon(Icons.Outlined.Tune, "Understood as", Modifier.size(PillDefaults.IconSize), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(chips) { chip ->
                    Pill(chip, tone = PillTone.Info)
                }
            }
        }
        result?.corrected?.takeIf { it.isNotEmpty() }?.let { fixes ->
            Note(buildAnnotatedString {
                append("Showing results for ")
                fixes.values.forEachIndexed { i, w ->
                    if (i > 0) append(", ")
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(w) }
                }
            })
        }
        if (result?.relaxed == true) Note(AnnotatedString("Nothing in ${result.query.categories.joinToString()}, so showing every category"))
        when {
            expanding -> Row(Modifier.padding(horizontal = Space.l, vertical = Space.xs), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(Space.m))
                Text("Finding related words on this phone…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            !result?.related.isNullOrEmpty() -> Row(Modifier.padding(horizontal = Space.l, vertical = Space.xs), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(Space.m))
                Text(
                    "Also searched: " + result!!.related.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Note(text: AnnotatedString) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = Space.l, vertical = Space.hair))
}

@Composable
internal fun HitRow(
    hit: SearchHit,
    conv: Conversation?,
    /** Messages this row stands for (one thread's): shown when more than one. */
    count: Int = 0,
    /** A merged group's sender ID this row is, beside the group's name. */
    sender: String? = null,
    /** The text is an unsent draft. */
    draft: Boolean = false,
    onClick: () -> Unit,
) {
    val highlight = MaterialTheme.colorScheme.primary
    val title = conv?.title ?: hit.address
    val excerpt = remember(hit.key, hit.matched) { excerpt(hit.body, hit.matched, highlight) }
    Row(
        Modifier.fillMaxWidth()
            .feedbackClickable(onClick = onClick).padding(horizontal = Space.l, vertical = Space.m),
        verticalAlignment = Alignment.Top,
    ) {
        Avatar(title, size = 40.dp)
        Spacer(Modifier.width(Space.m))
        // Name, sender ID and text on the left; time and count in a column of
        // their own on the right, so they line up on every row.
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (sender != null) {
                    Text(
                        "  $sender", style = MaterialTheme.typography.labelMedium.merge(MonoCode),
                        color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (hit.related) {
                    Spacer(Modifier.width(Space.s))
                    Icon(Icons.Outlined.AutoAwesome, "Related", Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.height(1.dp))
            Text(
                excerpt, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis,
                color = if (hit.unread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(Space.m))
        Column(horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (draft) Text("Draft · ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error, maxLines = 1)
                if (hit.category != null) {
                    Text(hit.category + " · ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                Text(
                    shortTime(hit.date), style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    color = if (hit.unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(Space.s))
            when {
                // Several: a count badge (filled when they're unread).
                count > 1 -> CountBadge(count, hit.unread)
                // One unread: the dot, as on the inbox's rows.
                hit.unread -> Box(
                    Modifier.padding(top = Space.xs, end = Space.xs).size(9.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .semantics { contentDescription = "Unread" }
                )
            }
        }
    }
}

/** How many messages a row stands for: a round badge, filled for unread ones. */
@Composable
internal fun CountBadge(count: Int, unread: Boolean) {
    val bg = if (unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest
    val fg = if (unread) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        Modifier.heightIn(min = 20.dp).widthIn(min = 20.dp).clip(CircleShape).background(bg)
            .padding(horizontal = Space.s)
            .semantics { contentDescription = if (unread) "$count unread" else "$count messages" },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (count > 999) "999+" else count.toString(), color = fg, maxLines = 1,
            style = MaterialTheme.typography.labelSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        )
    }
}

/**
 * The part of [body] around the first match, with every matched word
 * (each stem plus the rest of its word) in bold.
 */
fun excerpt(body: String, stems: Set<String>, color: androidx.compose.ui.graphics.Color): AnnotatedString {
    val text = body.replace(Regex("\\s+"), " ").trim()
    val patterns = stems.filter { it.isNotBlank() }.map { s ->
        if (s.any { it.code > 0x2E80 }) Regex(Regex.escape(s), RegexOption.IGNORE_CASE)
        else Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(s) + "[\\p{L}\\p{N}]*", RegexOption.IGNORE_CASE)
    }
    val ranges = patterns.flatMap { p -> p.findAll(text).map { it.range }.toList() }.sortedBy { it.first }
    val first = ranges.firstOrNull()?.first ?: 0
    var start = if (first > 50) text.lastIndexOf(' ', first - 30).coerceAtLeast(0) else 0
    if (start > 0) start += 1
    return buildAnnotatedString {
        if (start > 0) append("…")
        var at = start
        for (r in ranges) {
            if (r.first < at) continue
            append(text.substring(at, r.first))
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = color)) { append(text.substring(r.first, r.last + 1)) }
            at = r.last + 1
        }
        append(text.substring(at))
    }
}
