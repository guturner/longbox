package com.guturner.longbox.contract.common

import kotlinx.serialization.Serializable

@Serializable
data class ApplicationErrorDto(
    val code: String,
    val message: String,
    val retryAfterSeconds: Long? = null,
)
