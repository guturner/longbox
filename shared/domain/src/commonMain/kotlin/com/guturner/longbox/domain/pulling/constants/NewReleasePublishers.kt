package com.guturner.longbox.domain.pulling.constants

import com.guturner.longbox.domain.crediting.constants.ComicBookPublishers

/** Publishers fetched for the New Releases screen: every publisher the app knows, so each gets a filter chip. */
val NEW_RELEASE_PUBLISHERS: Set<String> = ComicBookPublishers.entries.map { it.value }.toSet()

/**
 * Publishers checked by default on the New Releases screen. Wider than [DEFAULT_PULL_LIST_PUBLISHERS];
 * the rest of [NEW_RELEASE_PUBLISHERS] start unchecked but are a tap away.
 */
val DEFAULT_NEW_RELEASE_PUBLISHERS: Set<String> = NEW_RELEASE_PUBLISHERS - setOf(
    ComicBookPublishers.ABLAZE_PUBLISHING.value,
    ComicBookPublishers.ARCHIE_COMICS.value,
)
