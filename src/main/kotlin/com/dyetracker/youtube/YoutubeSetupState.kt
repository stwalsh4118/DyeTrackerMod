package com.dyetracker.youtube

import kotlin.math.roundToInt

/** MCEF Modern's start-up stages, mirrored so the setup view can be worked out without MCEF (PBI 83). */
enum class SetupStage { NOT_STARTED, DOWNLOADING, EXTRACTING, INSTALL, INITIALIZING, DONE }

/** Where Chromium's setup stands, as the HUD panel's placeholder and Settings show it (PBI 83). */
sealed interface SetupView {
    /** Not downloaded, and not started this session. */
    data object NotInstalled : SetupView

    /** Installed, not started this session. */
    data object Installed : SetupView

    /** Downloading, [percent] done, or null when MCEF doesn't know. */
    data class Downloading(val percent: Int?) : SetupView

    /** Unpacking the download. */
    data object Extracting : SetupView

    /** Installing or starting Chromium. */
    data object Starting : SetupView

    /** Chromium is running. */
    data object Ready : SetupView

    /** Chromium couldn't start this session. */
    data object Failed : SetupView
}

/** Works out [SetupView] and its text (PBI 83). Pure, so it is tested without MCEF. */
object YoutubeSetupState {

    private const val DOWNLOADING_PREFIX = "Downloading Chromium"

    /**
     * The view for Chromium [installed] on disk, MCEF's [stage] (null when not started this
     * session) and [percent] (below 0 when unknown, else 0–100), and whether start-up [failed]. A
     * failure wins over every stage: MCEF reports DONE when start-up fails too.
     */
    fun view(installed: Boolean, stage: SetupStage?, percent: Float, failed: Boolean): SetupView = when {
        failed -> SetupView.Failed
        stage == null -> if (installed) SetupView.Installed else SetupView.NotInstalled
        else -> when (stage) {
            SetupStage.DOWNLOADING -> SetupView.Downloading(percent.takeIf { it >= 0f }?.roundToInt())
            SetupStage.EXTRACTING -> SetupView.Extracting
            SetupStage.NOT_STARTED, SetupStage.INSTALL, SetupStage.INITIALIZING -> SetupView.Starting
            SetupStage.DONE -> SetupView.Ready
        }
    }

    /** The text for [view], such as "Downloading Chromium 42%". */
    fun label(view: SetupView): String = when (view) {
        SetupView.NotInstalled -> "Not installed"
        SetupView.Installed -> "Installed"
        is SetupView.Downloading -> view.percent?.let { "$DOWNLOADING_PREFIX $it%" } ?: "$DOWNLOADING_PREFIX…"
        SetupView.Extracting -> "Extracting Chromium…"
        SetupView.Starting -> "Starting Chromium…"
        SetupView.Ready -> "Ready"
        SetupView.Failed -> YoutubeConstants.FAILED_MESSAGE
    }

    /**
     * True when Chromium can be used without a download: it is [installed], or its start-up has
     * already begun this session ([initializationStarted]). When false, starting it would download
     * Chromium, which only the confirm dialog may do.
     */
    fun chromiumAvailable(installed: Boolean, initializationStarted: Boolean): Boolean =
        installed || initializationStarted

    /**
     * True when `remove` can delete Chromium now: only before it has started this session
     * ([initializationStarted] false), as a running Chromium holds its files open.
     */
    fun removeNow(initializationStarted: Boolean): Boolean = !initializationStarted
}
