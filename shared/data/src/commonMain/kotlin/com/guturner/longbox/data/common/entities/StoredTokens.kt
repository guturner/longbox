package com.guturner.longbox.data.common.entities

/** Tokens issued by the Longbox server to native clients. */
data class StoredTokens(
    val accessToken: String,
    val refreshToken: String,
)
