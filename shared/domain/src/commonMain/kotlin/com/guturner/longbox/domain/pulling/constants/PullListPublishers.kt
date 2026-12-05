package com.guturner.longbox.domain.pulling.constants

import com.guturner.longbox.domain.crediting.constants.ComicBookPublishers

enum class PullListPublishers

/**
 * Publishers the pull list cares about.
 * Names must match Metron's publisher index exactly. Verified against https://metron.cloud/api/publisher/
 */
val DEFAULT_PULL_LIST_PUBLISHERS = setOf(
    ComicBookPublishers.DC_COMICS.value,
    ComicBookPublishers.DYNAMITE_ENTERTAINMENT.value,
    ComicBookPublishers.MARVEL.value,
    ComicBookPublishers.TITAN_COMICS.value,
)
