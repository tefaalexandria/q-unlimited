package com.tefaalexandria.qwenchat

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/**
 * A small reader for the formatting the models actually write: bold, italic,
 * inline code, fenced code blocks, headings and bullet lines.
 *
 * The replies used to be shown as raw text, so every `**` the model printed
 * reached the screen as two asterisks. Nothing here is a full markdown engine:
 * it only removes the markers it understands and keeps everything else exactly
 * as the model wrote it, including Arabic text and line breaks.
 */
object Md {

    /** One piece of a reply: either prose or a fenced code block. */
    data class Block(val code: Boolean, val text: String)

    /** Splits a reply on ``` fences. An unclosed fence keeps the rest as code. */
    fun blocks(src: String): List<Block> {
        val out = ArrayList<Block>()
        val buf = StringBuilder()
        var inCode = false
        fun flush() {
            if (buf.isNotEmpty()) {
                out.add(Block(inCode, buf.toString().trimEnd('\n')))
                buf.setLength(0)
            }
        }
        for (line in src.replace("\r\n", "\n").split("\n")) {
            if (line.trimStart().startsWith("```")) {
                flush()
                inCode = !inCode
                continue
            }
            buf.append(line).append('\n')
        }
        flush()
        return if (out.isEmpty()) listOf(Block(false, src)) else out
    }

    /** Cleans one prose line: heading marks and bullet dashes become plain text. */
    fun clean(line: String): String {
        val t = line.trimStart()
        if (t.startsWith("#")) {
            val body = t.trimStart('#').trimStart()
            return body
        }
        val indent = line.length - t.length
        val pad = " ".repeat(indent)
        if (t.startsWith("- ") || t.startsWith("* ") || t.startsWith("• ")) return pad + "• " + t.drop(2)
        return line
    }

    /** Applies the inline styles; unknown markers stay as they are. */
    fun inline(
        text: String,
        body: Color,
        codeBg: Color,
        mono: FontFamily = FontFamily.Monospace
    ): AnnotatedString = buildAnnotatedString {
        val src = text
        val sb = StringBuilder()
        var i = 0
        var bold = false
        var italic = false
        var code = false

        fun push() {
            if (sb.isEmpty()) return
            val chunk = sb.toString()
            sb.setLength(0)
            val style = SpanStyle(
                color = body,
                fontWeight = if (bold) FontWeight.Bold else null,
                fontStyle = if (italic) FontStyle.Italic else null,
                fontFamily = if (code) mono else null,
                background = if (code) codeBg else Color.Unspecified
            )
            withStyle(style) { append(chunk) }
        }

        while (i < src.length) {
            val rest = src.length - i
            when {
                rest >= 2 && src.startsWith("**", i) -> { push(); bold = !bold; i += 2 }
                rest >= 2 && src.startsWith("__", i) -> { push(); bold = !bold; i += 2 }
                src[i] == '`' -> { push(); code = !code; i += 1 }
                src[i] == '*' && !code -> { push(); italic = !italic; i += 1 }
                // An underscore opens italics only at a word boundary, so snake_case stays
                // as typed; once italics are open, any underscore closes them again.
                src[i] == '_' && !code && (italic || i == 0 || !src[i - 1].isLetterOrDigit()) -> {
                    push(); italic = !italic; i += 1
                }
                else -> { sb.append(src[i]); i += 1 }
            }
        }
        push()
    }
}
