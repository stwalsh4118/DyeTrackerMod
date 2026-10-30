package com.dyetracker.session

import com.dyetracker.api.SessionDetail
import com.dyetracker.client.currentScreen
import com.dyetracker.config.ConfigManager
import com.dyetracker.data.PlayerRngData
import com.dyetracker.data.RngDataStore
import com.dyetracker.ui.components.PanelWidget
import com.dyetracker.ui.components.TextWidget
import com.dyetracker.ui.core.HorizontalAlignment
import com.dyetracker.ui.core.Widget
import com.dyetracker.ui.edit.WidgetEditScreen
import com.dyetracker.ui.hud.HudWidgetEntry
import com.dyetracker.ui.hud.HudWidgetRegistry
import com.dyetracker.ui.layout.Column
import com.dyetracker.ui.theme.HudTint
import com.dyetracker.ui.theme.UiTheme
import net.minecraft.client.Minecraft

/**
 * Wires the session HUD widget into the UI toolkit (PBI 89). Registers a [HudWidgetRegistry]
 * provider that, each frame, builds the [sessionWidgetLines] for [GrindSessions.current]: the
 * timer on the local clock, the focus (or top 3) dye lines from the last tick, and the live
 * counters ([liveCounters]: the last tick's gains plus what the mod counted since
 * [GrindSessions.localAtTick]). With no running session it draws nothing, except in the HUD edit
 * screen, where it is a placeholder so it can still be placed.
 *
 * The single [SessionWidgetConfig] placement is supplied with [SessionPlacementEditor], so the
 * widget gets drag-to-move, scroll-to-scale, visibility toggle, F1-hide, bounce and persisted
 * placement from the toolkit.
 */
object SessionHudFeature {

    /** Vertical gap between the widget's lines, in GUI pixels. */
    private const val LINE_GAP_PX = 3

    /** The RNG data [localCounters] last flattened, and what it flattened to. Render thread only. */
    private var lastData: PlayerRngData? = null
    private var lastCounters: Map<String, Long> = emptyMap()

    /**
     * Seed the placement (so edit mode always has a target) and register the HUD provider. Call
     * once at client init.
     */
    fun register() {
        if (ConfigManager.sessionPlacements.all().isEmpty()) {
            ConfigManager.sessionPlacements.add(SessionWidgetConfig())
        }
        HudWidgetRegistry.register {
            val placement = ConfigManager.sessionPlacements.all().firstOrNull() ?: SessionWidgetConfig()
            val lines = sessionWidgetLines(
                detail = GrindSessions.current,
                visible = placement.visible,
                editing = Minecraft.getInstance().currentScreen() is WidgetEditScreen,
                nowMs = System.currentTimeMillis(),
                live = ::live,
            )
            if (lines.isEmpty()) emptyList() else listOf(HudWidgetEntry(placement, widget(lines), SessionPlacementEditor))
        }
    }

    /**
     * [detail]'s live counters. Without a recorded tick for it (a session picked up by a command
     * rather than a start, tick or resume) the mod's counters add nothing until its next tick.
     */
    private fun live(detail: SessionDetail): List<LiveCounter> {
        val now = localCounters()
        val atTick = GrindSessions.localAtTick?.takeIf { it.sessionId == detail.id }?.counters ?: now
        return liveCounters(detail, atTick, now)
    }

    /** The mod's counters now, flattened again only when the RNG data changed since the last frame. */
    private fun localCounters(): Map<String, Long> {
        val data = RngDataStore.getData()
        if (data != lastData) {
            lastCounters = flattenRngCounters(data)
            lastData = data
        }
        return lastCounters
    }

    /** The header line, then the rest in secondary text, on the HUD panel. */
    private fun widget(lines: List<String>): Widget = PanelWidget(
        child = Column(
            children = lines.mapIndexed { index, text ->
                TextWidget(text, color = if (index == 0) UiTheme.Colors.TEXT_PRIMARY else UiTheme.Colors.TEXT_SECONDARY)
            },
            spacing = LINE_GAP_PX,
            crossAxisAlignment = HorizontalAlignment.START,
        ),
        background = HudTint.panelBackground(),
        border = HudTint.panelBorder(),
    )
}
