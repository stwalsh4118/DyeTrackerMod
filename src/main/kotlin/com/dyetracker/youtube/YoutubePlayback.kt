package com.dyetracker.youtube

/** The pause rules and volume of the YouTube player (PBI 83), with no Minecraft state. */
object YoutubePlayback {

    private const val MASTER_MIN = 0f
    private const val MASTER_MAX = 1f

    /** The volume slider's lowest value. */
    private const val SLIDER_MIN = 0.0

    /** The volume slider's highest value. */
    private const val SLIDER_MAX = 1.0

    /**
     * Whether the player is on screen: YouTube is [enabled], the player is [inWorld], the DyeTracker
     * menu or a screen on its near-opaque background isn't open ([menuOpen], Q29), and either the
     * control screen is open ([controlScreenOpen]) or the HUD panel is drawn: [widgetVisible], and
     * not [hudHidden] by F1 unless the HUD edit screen is open ([editScreenOpen]), which draws the
     * live video with F1 on too.
     */
    fun panelShown(
        enabled: Boolean,
        inWorld: Boolean,
        hudHidden: Boolean,
        widgetVisible: Boolean,
        controlScreenOpen: Boolean,
        editScreenOpen: Boolean,
        menuOpen: Boolean,
    ): Boolean =
        enabled && inWorld && !menuOpen &&
            (controlScreenOpen || (widgetVisible && (!hudHidden || editScreenOpen)))

    /**
     * The volume to give the player: [volumePercent] (clamped to 0–100) scaled by Minecraft's
     * [master] volume (clamped to 0–1), rounded half up.
     */
    fun effectiveVolume(volumePercent: Int, master: Float): Int {
        val percent = volumePercent.coerceIn(YoutubeConstants.VOLUME_MIN, YoutubeConstants.VOLUME_MAX)
        return Math.round(percent * master.coerceIn(MASTER_MIN, MASTER_MAX))
    }

    /**
     * The volume percent for the Settings volume slider's [value] (clamped to 0–1), rounded half
     * up to a whole percent.
     */
    fun percentFromSlider(value: Double): Int =
        Math.round(value.coerceIn(SLIDER_MIN, SLIDER_MAX) * YoutubeConstants.VOLUME_MAX).toInt()

    /** The Settings volume slider's value for a volume [percent] (clamped to 0–100). */
    fun sliderFromPercent(percent: Int): Double =
        percent.coerceIn(YoutubeConstants.VOLUME_MIN, YoutubeConstants.VOLUME_MAX) / YoutubeConstants.VOLUME_MAX.toDouble()

    /**
     * Script that moves the video [deltaSeconds] from where it is (negative is back), clamped to
     * [YoutubeConstants.SEEK_LIMIT_SECONDS] either way. The relay page ignores it while the video
     * hasn't started, so a seek never starts an unseen video.
     */
    fun seekJs(deltaSeconds: Int): String {
        val delta = deltaSeconds.coerceIn(-YoutubeConstants.SEEK_LIMIT_SECONDS, YoutubeConstants.SEEK_LIMIT_SECONDS)
        return relayJs("seek($delta)")
    }
}

/** A change in whether the player is on screen. */
enum class ShowEdge { SHOW, HIDE }

/** Turns the per-tick "is the player on screen" answer into [ShowEdge]s. Starts not shown. */
class ShowHideTracker {

    private var shown = false

    /** [ShowEdge.SHOW] when [shown] turns true, [ShowEdge.HIDE] when it turns false, else null. */
    fun update(shown: Boolean): ShowEdge? {
        if (shown == this.shown) return null
        this.shown = shown
        return if (shown) ShowEdge.SHOW else ShowEdge.HIDE
    }

    /** Count as not shown again, without an edge. */
    fun reset() {
        shown = false
    }
}
