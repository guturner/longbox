package com.guturner.longbox.domain.sorting.constants

/** What a container is, and how many comics it holds when full ([capacity] is null for no limit). */
enum class ContainerKind(val capacity: Int?) {
    STACK(null),
    SHORT_BOX(100),
    LONG_BOX(250),
}
