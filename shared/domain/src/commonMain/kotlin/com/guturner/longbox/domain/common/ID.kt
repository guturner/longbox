package com.guturner.longbox.domain.common

import kotlin.jvm.JvmInline

@JvmInline
value class ComicBookId(val value: Long)

@JvmInline
value class ComicBookCollectionEntryId(val value: String)

@JvmInline
value class ComicBookCreatorId(val value: Long)

@JvmInline
value class ComicBookSeriesId(val value: Long)

@JvmInline
value class ContainerId(val value: String)

@JvmInline
value class PublisherId(val value: Long)

@JvmInline
value class StoryArcId(val value: Long)

@JvmInline
value class UserStoryArcId(val value: String)
