package com.guturner.longbox.data.common.clients

/**
 * Takes out of logged text what mustn't be shown or shared (#155): tokens, passwords, keys, and who the account is
 * (OWASP Logging Cheat Sheet, "Data to exclude"). Works on JSON that's been cut short, too.
 */
internal object LogRedactor {
    const val REDACTED = "<redacted>"

    private const val SENSITIVE = "token|password|secret|credential|cookie|authorization|api_?key|email|displayName|googleSub"
    private val jsonField = Regex(""""([^"\\]*(?:$SENSITIVE)[^"\\]*)"\s*:\s*"(?:[^"\\]|\\.)*(?:"|$)""", RegexOption.IGNORE_CASE)
    private val queryParameter = Regex("([?&][^=&]*(?:$SENSITIVE)[^=&]*=)[^&#]*", RegexOption.IGNORE_CASE)

    fun body(text: String): String = jsonField.replace(text) { "\"${it.groupValues[1]}\":\"$REDACTED\"" }

    fun url(url: String): String = queryParameter.replace(url) { it.groupValues[1] + REDACTED }
}
