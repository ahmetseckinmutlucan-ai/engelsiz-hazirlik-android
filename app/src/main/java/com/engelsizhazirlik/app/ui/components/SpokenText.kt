package com.engelsizhazirlik.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.engelsizhazirlik.app.parser.TurkishExamTextNormalizer

/**
 * Renders exam displayText visually (turning [[U]]...[[/U]] into crisp underlined spans)
 * while exposing spokenText via SemanticsProperties.Text (NOT contentDescription!) inside a
 * clearAndSetSemantics node so TalkBack & Jieshuo keep character/word/sentence granularity
 * with zero duplicate speech.
 */
@Composable
fun SpokenText(
    displayText: String,
    spokenText: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    fontWeight: FontWeight? = null,
    isHeading: Boolean = false
) {
    val visualAnnotated = remember(displayText) {
        buildUnderlinedAnnotatedString(displayText)
    }
    Box(
        modifier = modifier.clearAndSetSemantics {
            @Suppress("DEPRECATION")
            text = AnnotatedString(spokenText)
            if (isHeading) {
                heading()
            }
        }
    ) {
        Text(
            text = visualAnnotated,
            color = color,
            style = style,
            fontWeight = fontWeight
        )
    }
}

fun buildUnderlinedAnnotatedString(raw: String): AnnotatedString {
    val startTag = TurkishExamTextNormalizer.UNDERLINE_START
    val endTag = TurkishExamTextNormalizer.UNDERLINE_END
    if (!raw.contains(startTag)) return AnnotatedString(raw)

    return buildAnnotatedString {
        var cursor = 0
        while (cursor < raw.length) {
            val openIdx = raw.indexOf(startTag, cursor)
            if (openIdx < 0) {
                append(raw.substring(cursor))
                break
            }
            if (openIdx > cursor) {
                append(raw.substring(cursor, openIdx))
            }
            val contentStart = openIdx + startTag.length
            val closeIdx = raw.indexOf(endTag, contentStart)
            if (closeIdx < 0) {
                append(raw.substring(contentStart))
                break
            }
            val underlined = raw.substring(contentStart, closeIdx)
            val spanStart = length
            append(underlined)
            addStyle(
                style = SpanStyle(
                    textDecoration = TextDecoration.Underline,
                    fontWeight = FontWeight.Bold
                ),
                start = spanStart,
                end = length
            )
            cursor = closeIdx + endTag.length
        }
    }
}
