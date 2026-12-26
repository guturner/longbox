package com.guturner.longbox.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val RELEASES_API = "https://api.github.com/repos/guturner/longbox/releases/latest"

internal data class ReleaseInfo(
    val version: String,
    val htmlUrl: String,
)

/** The newest release on GitHub, or null when it can't be had (offline, rate-limited, or an answer it can't read). */
internal suspend fun fetchLatestRelease(read: (String) -> String = { java.net.URL(it).readText() }): ReleaseInfo? = withContext(Dispatchers.IO) {
    runCatching { parseRelease(read(RELEASES_API)) }.getOrNull()
}

/** The version (without its "v") and page of the release GitHub's API describes in [json]. */
internal fun parseRelease(json: String): ReleaseInfo? {
    val tag = Regex(""""tag_name"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.get(1) ?: return null
    val url = Regex(""""html_url"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.get(1) ?: return null
    return ReleaseInfo(tag.removePrefix("v"), url)
}

/** Whether [latest] is a later major.minor.patch than [current]. */
internal fun isNewer(
    latest: String,
    current: String,
): Boolean {
    fun parse(v: String) = v.split(".").map { it.toIntOrNull() ?: 0 }
    val l = parse(latest)
    val c = parse(current)
    for (i in 0..2) {
        val lv = l.getOrElse(i) { 0 }
        val cv = c.getOrElse(i) { 0 }
        if (lv != cv) return lv > cv
    }
    return false
}
