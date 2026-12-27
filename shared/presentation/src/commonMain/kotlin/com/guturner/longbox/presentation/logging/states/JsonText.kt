package com.guturner.longbox.presentation.logging.states

/** Lays JSON out over lines, to read (#155). Text that isn't JSON comes back as it is, and JSON cut short as far as it goes. */
object JsonText {
    private const val INDENT = "  "

    fun pretty(text: String): String {
        val start = text.trimStart()
        if (!start.startsWith('{') && !start.startsWith('[')) return text
        val out = StringBuilder()
        var depth = 0
        var inString = false
        var isEscaped = false

        fun newLine() = out.append('\n').append(INDENT.repeat(depth))
        start.forEachIndexed { index, char ->
            when {
                inString -> {
                    out.append(char)
                    if (char == '"' && !isEscaped) inString = false
                    isEscaped = char == '\\' && !isEscaped
                }

                char == '"' -> {
                    inString = true
                    out.append(char)
                }

                char == '{' || char == '[' -> {
                    out.append(char)
                    depth++
                    // {} and [] stay together.
                    if (start.nextAfter(index) != closing(char)) newLine()
                }

                char == '}' || char == ']' -> {
                    depth = (depth - 1).coerceAtLeast(0)
                    if (start.previousBefore(index) != opening(char)) newLine()
                    out.append(char)
                }

                char == ',' -> {
                    out.append(char)
                    newLine()
                }

                char == ':' -> out.append(": ")

                !char.isWhitespace() -> out.append(char)
            }
        }
        return out.toString()
    }

    private fun closing(open: Char) = if (open == '{') '}' else ']'

    private fun opening(close: Char) = if (close == '}') '{' else '['

    private fun String.nextAfter(index: Int): Char? = (index + 1..lastIndex).firstOrNull { !this[it].isWhitespace() }?.let(::get)

    private fun String.previousBefore(index: Int): Char? = (index - 1 downTo 0).firstOrNull { !this[it].isWhitespace() }?.let(::get)
}
