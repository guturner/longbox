package com.guturner.longbox.contract.session.dtos

import kotlinx.serialization.Serializable

/**
 * What an app is told before it signs in (FIX-103): which server this is, whatever address it was reached at, and whether
 * it's been given a Google client to sign people in with.
 */
@Serializable
data class ServerInfoResponse(
    val serverId: String,
    val signInReady: Boolean,
)

/**
 * The one-time code the browser brought back from signing in, and the secret behind the challenge the app sent with it
 * (PKCE). [client] is "web" (cookies) or "native" (bearer).
 */
@Serializable
data class SignInCodeRequest(
    val code: String,
    val verifier: String,
    val client: String,
)

/** Apps from before FIX-103: a Google ID token exchanged for Longbox tokens. [client] is "web" (cookies) or "native" (bearer). */
@Serializable
data class GoogleSignInRequest(
    val idToken: String,
    val client: String,
)

@Serializable
data class RefreshRequest(val refreshToken: String)

/** Native clients only. Web clients receive the same tokens as HttpOnly cookies instead. */
@Serializable
data class TokenResponse(
    val accessToken: String,
    val accessTokenExpiresInSeconds: Long,
    val refreshToken: String,
)

@Serializable
data class MeResponse(
    val email: String,
    val displayName: String?,
)
