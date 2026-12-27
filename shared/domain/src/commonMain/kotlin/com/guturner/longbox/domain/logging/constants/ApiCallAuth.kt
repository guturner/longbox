package com.guturner.longbox.domain.logging.constants

/** How a request says who it's from. Never the token or cookie itself, which isn't logged. */
enum class ApiCallAuth { NONE, BEARER, COOKIE }
