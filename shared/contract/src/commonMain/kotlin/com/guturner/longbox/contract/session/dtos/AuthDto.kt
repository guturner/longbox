package com.guturner.longbox.contract.session.dtos

import kotlinx.serialization.Serializable

/** Google ID token exchanged for Longbox tokens. [client] is "web" (cookies) or "native" (bearer). */
@Serializable
data class GoogleSignInRequest(
    val idToken: String,
    val client: String
)

@Serializable
data class RefreshRequest(
    val refreshToken: String
)

/** Native clients only. Web clients receive the same tokens as HttpOnly cookies instead. */
@Serializable
data class TokenResponse(
    val accessToken: String,
    val accessTokenExpiresInSeconds: Long,
    val refreshToken: String
)

@Serializable
data class MeResponse(
    val email: String,
    val displayName: String?
)
