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
