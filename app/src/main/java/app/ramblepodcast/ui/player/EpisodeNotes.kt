package app.ramblepodcast.ui.player

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.text.Html
import android.text.SpannableString
import android.text.style.URLSpan
import android.text.util.Linkify
import android.widget.Toast
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.core.net.toUri
import androidx.core.text.htmlEncode

private data class NoteLink(val start: Int, val end: Int, val url: String)

internal fun notesWithLinks(context: Context, raw: String, color: Color): AnnotatedString {
    val cleaned = raw.replace("\r\n", "\n").trim()
    val htmlSource =
        if (cleaned.contains('<')) cleaned
        else
            cleaned.htmlEncode()
                .replace(Regex("\n{2,}"), "<br><br>")
                .replace("\n", "<br>")
    val html = Html.fromHtml(htmlSource, Html.FROM_HTML_MODE_LEGACY)
    val plain = SpannableString(html.toString())
    Linkify.addLinks(plain, Linkify.WEB_URLS)
    val links = ArrayList<NoteLink>()
    fun safeWeb(value: String): Boolean {
        return try {
            val url = java.net.URI(value)
            val scheme = url.scheme
            (scheme.equals("https", ignoreCase = true) ||
                scheme.equals("http", ignoreCase = true)) &&
                url.host != null &&
                url.rawUserInfo == null
        } catch (_: Exception) {
            false
        }
    }
    fun collect(text: android.text.Spanned) {
        text.getSpans(0, text.length, URLSpan::class.java).forEach { span ->
            val from = text.getSpanStart(span)
            val to = text.getSpanEnd(span)
            if (
                from >= 0 &&
                    to > from &&
                    safeWeb(span.url) &&
                    links.none { from < it.end && to > it.start }
            )
                links.add(NoteLink(from, to, span.url))
        }
    }
    collect(html)
    collect(plain)
    val content = html.toString().trimEnd()
    val builder = AnnotatedString.Builder(content)
    html.getSpans(0, html.length, android.text.style.StyleSpan::class.java).forEach { span ->
        val from = html.getSpanStart(span).coerceIn(0, content.length)
        val to = html.getSpanEnd(span).coerceIn(from, content.length)
        val style = span.style
        if (to > from)
            builder.addStyle(
                SpanStyle(
                    fontWeight =
                        if (style and android.graphics.Typeface.BOLD != 0) FontWeight.SemiBold
                        else null,
                    fontStyle =
                        if (style and android.graphics.Typeface.ITALIC != 0)
                            androidx.compose.ui.text.font.FontStyle.Italic
                        else null,
                ),
                from,
                to,
            )
    }
    val styles =
        TextLinkStyles(style = SpanStyle(color = color, textDecoration = TextDecoration.Underline))
    links.forEach { (from, to, url) ->
        if (to <= builder.length)
            builder.addLink(
                LinkAnnotation.Url(url, styles) {
                    try {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, url.toUri())
                                .addCategory(Intent.CATEGORY_BROWSABLE)
                        )
                    } catch (_: ActivityNotFoundException) {
                        android.widget.Toast.makeText(
                                context,
                                "No browser available",
                                android.widget.Toast.LENGTH_SHORT,
                            )
                            .show()
                    }
                },
                from,
                to,
            )
    }
    return builder.toAnnotatedString()
}
