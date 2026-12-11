package com.guturner.longbox.domain.crediting.constants

/**
 * Publishers the app knows by name. Each [value] must match Metron's publisher index exactly,
 * since Metron's `publisher_name` filter and release labels both use it.
 * Names and ids generated with `scripts/metron-publishers.py`.
 */
enum class ComicBookPublishers(
    val value: String,
    val metronId: Long,
) {
    ABLAZE_PUBLISHING("Ablaze Publishing", 53),
    ARCHIE_COMICS("Archie Comics", 13),
    BENITEZ_PRODUCTIONS("Benitez Productions", 262),
    BOOM_STUDIOS("Boom! Studios", 20),
    DARK_HORSE_COMICS("Dark Horse Comics", 3),
    DC_COMICS("DC Comics", 2),
    DYNAMITE_ENTERTAINMENT("Dynamite Entertainment", 21),
    IDW_PUBLISHING("IDW Publishing", 6),
    IMAGE_COMICS("Image Comics", 4),
    MARVEL("Marvel", 1),
    TITAN_COMICS("Titan Comics", 123),
}
