package com.guturner.longbox.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import com.guturner.longbox.ui.LocalPlatform

/** Settings → About (#234): this app's version, and credit for where its comic data comes from. */
@Composable
internal fun About() {
    val style = MaterialTheme.typography.bodyMedium
    val linkStyles = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    Text("Longbox Version: ${LocalPlatform.current.environment.appVersion ?: "Unknown"}", style = style)
    Text(
        buildAnnotatedString {
            append("CC BY-SA 4.0: ")
            withLink(LinkAnnotation.Url("https://metron.cloud", linkStyles)) { append("Metron") }
            append(", ")
            withLink(LinkAnnotation.Url("https://comicvine.gamespot.com", linkStyles)) { append("ComicVine") }
        },
        style = style,
    )
}
