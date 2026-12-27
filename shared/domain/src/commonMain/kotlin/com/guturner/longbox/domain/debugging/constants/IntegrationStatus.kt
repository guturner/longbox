package com.guturner.longbox.domain.debugging.constants

/** Whether the server can use an outside service, as far as its configuration and the service's answers say. */
enum class IntegrationStatus(val label: String) {
    READY("ready"),

    /** `enabled: false` in `integrations.yml`. */
    OFF("switched off"),

    /** On, but its keys aren't set, so it's skipped. */
    NO_KEYS("no keys set"),

    /** It refused the server's credentials or blocked it, so nothing more is sent until the server restarts. */
    REJECTED("credentials rejected"),
}
