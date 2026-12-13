package org.jusapps.jusms.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Title, site and picture of a web page, read from its Open Graph tags.
 * Fetched only for links people send (see the caller), at most 256 KB of
 * HTML and 2 MB of image, and kept in memory for the session.
 */
object LinkPreviews {
    data class Preview(val url: String, val title: String, val site: String, val image: ImageBitmap?)

    private val cache = LruCache<String, Result<Preview?>>(64)
    private val firstLink = Regex("https?://[^\\s<>\"]+", RegexOption.IGNORE_CASE)

    fun linkIn(text: String): String? = firstLink.find(text)?.value?.trimEnd('.', ',', ')', '!', '?')

    private fun open(url: String): HttpURLConnection? {
        var current = url
        repeat(4) {
            val c = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000; readTimeout = 5000
                instanceFollowRedirects = false
                // A generic client name: nothing about the user or the app's install.
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) LinkPreview")
                setRequestProperty("Accept", "text/html,image/*")
            }
            if (c.responseCode in 300..399) {
                val next = c.getHeaderField("Location") ?: return null
                c.disconnect()
                current = URL(URL(current), next).toString()
                if (!current.startsWith("http")) return null
            } else return c.takeIf { it.responseCode in 200..299 }
        }
        return null
    }

    private fun meta(html: String, vararg names: String): String? = names.firstNotNullOfOrNull { n ->
        Regex("<meta[^>]+(?:property|name)=[\"']${Regex.escape(n)}[\"'][^>]*content=[\"']([^\"']+)", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
            ?: Regex("<meta[^>]+content=[\"']([^\"']+)[\"'][^>]*(?:property|name)=[\"']${Regex.escape(n)}[\"']", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
    }

    private fun unescape(s: String) = androidx.core.text.HtmlCompat.fromHtml(s, androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY).toString().trim()

    suspend fun load(url: String): Preview? = withContext(Dispatchers.IO) {
        cache.get(url)?.let { return@withContext it.getOrNull() }
        val result = runCatching {
            val c = open(url) ?: return@runCatching null
            if (c.contentType?.startsWith("text/html") != true) { c.disconnect(); return@runCatching null }
            val html = c.inputStream.use { input ->
                val buf = ByteArray(256 * 1024)
                var n = 0
                while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r < 0) break; n += r }
                String(buf, 0, n, Charsets.UTF_8)
            }
            c.disconnect()
            val title = meta(html, "og:title", "twitter:title")
                ?: Regex("<title[^>]*>([^<]{1,300})</title>", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
                ?: return@runCatching null
            val site = meta(html, "og:site_name") ?: Uri.parse(url).host?.removePrefix("www.").orEmpty()
            val image = meta(html, "og:image", "twitter:image")?.let { img ->
                runCatching {
                    val ic = open(URL(URL(url), img).toString()) ?: return@runCatching null
                    if (ic.contentLength > 2_000_000) { ic.disconnect(); return@runCatching null }
                    val bytes = ic.inputStream.use { it.readBytes() }
                    ic.disconnect()
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (bounds.outWidth / sample > 800) sample *= 2
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
                }.getOrNull()
            }
            Preview(url, unescape(title), unescape(site), image)
        }
        cache.put(url, result)
        result.getOrNull()
    }
}

@Composable
fun LinkPreviewCard(url: String, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val preview by produceState<LinkPreviews.Preview?>(null, url) { value = LinkPreviews.load(url) }
    val p = preview ?: return
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth().padding(top = Space.m)
            .clickable(onClickLabel = "Open link") { onOpen(p.url) },
    ) {
        Column {
            p.image?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(140.dp)) }
            Column(Modifier.padding(horizontal = Space.m, vertical = Space.m)) {
                Text(p.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(p.site, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}
