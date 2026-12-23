package com.dyetracker.session

/*
 * Constants for grind sessions (PBI 89).
 */

/** How long a start or stop waits for the RNG sync to flush first; a timeout is ignored. */
const val SESSION_SYNC_FLUSH_TIMEOUT_MS = 10_000L

/** The API's `error` code for a start while a session is already running (409). */
const val SESSION_OPEN_CODE = "SESSION_OPEN"

/** The `/dyetracker session` command, the root of every session usage and click command. */
const val SESSION_COMMAND = "/dyetracker session"

/** The `/dyetracker session` usage, shown for the bare command. */
const val SESSION_USAGE = "$SESSION_COMMAND start [dye...] | replace [dye...] | stop | status"

/** The subcommand that ends the running session and starts a new one. */
const val SESSION_REPLACE_SUBCOMMAND = "replace"

/** How many dyes a summary lists when the session has no focus dyes. */
const val SESSION_SUMMARY_TOP_DYES = 3

/** A session's `status` while it runs (it is then `finalizing`, then `ended`). */
const val SESSION_STATUS_RUNNING = "running"

/** How often the mod ticks a running session while connected: the API captures its gains. */
const val SESSION_TICK_INTERVAL_MS = 5 * 60_000L

/** How long after leaving a server a running session is stopped, at the time it disconnected. */
const val SESSION_DISCONNECT_GRACE_MS = 10 * 60_000L

/** How long after a manual stop the mod settles the session, if the game is still open. */
const val SESSION_SETTLE_DELAY_MS = 5 * 60_000L

/** The session HUD widget's placement id (its persistence and edit-screen key). */
const val SESSION_WIDGET_ID = "session"

/** How many live counter lines the session HUD widget shows at most. */
const val SESSION_HUD_MAX_COUNTER_LINES = 4

/** A session's `status` once stopped, until it is settled with its final capture (then `ended`). */
const val SESSION_STATUS_FINALIZING = "finalizing"

/** How long the Sessions tab's Delete waits for its confirming click before it resets. */
const val SESSION_DELETE_CONFIRM_MS = 3_000L
