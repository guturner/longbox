package com.guturner.longbox.android

/**
 * The server every release before FIX-103 was built for: its author's own. A phone that's signed in without having saved a
 * server can only be one of theirs, so it carries on with that one instead of asking. Delete this once they've all updated.
 */
internal fun serverBeforeTheyWereChosen(isSignedIn: Boolean): String? = if (isSignedIn) "https://oraclenas.tailb0675e.ts.net" else null
