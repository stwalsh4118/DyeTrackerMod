package com.dyetracker.ui.hud

import com.dyetracker.ui.core.PlacementEditor
import com.dyetracker.ui.core.Rect
import com.dyetracker.ui.core.Widget
import com.dyetracker.ui.core.WidgetPlacement
import com.dyetracker.ui.edit.WidgetConfigPanel
import net.minecraft.client.input.MouseButtonEvent
import java.util.concurrent.CopyOnWriteArrayList

/** A part of a widget that takes the mouse in the edit screen instead of being dragged (PBI 83). Coordinates are widget-local GUI px, before the placement scale. */
interface InteractiveRegion {
    fun area(): Rect
    fun mouseMoved(localX: Double, localY: Double)
    fun mouseClicked(localX: Double, localY: Double, click: MouseButtonEvent, doubled: Boolean)
    fun mouseReleased(localX: Double, localY: Double, click: MouseButtonEvent)
}

/**
 * The mouse buttons held during one press on an [InteractiveRegion], each with its press [E] (PBI 83).
 * The press lasts until every one of them is released, in any order: MCEF counts the button pressed
 * last as held until that same button's release (and then sends every move as a drag), so each held
 * button's release must reach the region.
 */
class HeldButtons<E> {

    private val held = LinkedHashMap<Int, E>()

    /** Hold [button], pressed by [event]; true when it starts the hold. A button already held keeps its first press. */
    fun press(button: Int, event: E): Boolean {
        val starts = held.isEmpty()
        held.putIfAbsent(button, event)
        return starts
    }

    /** Let go of [button]; true when it was held, so its release belongs to the hold. */
    fun release(button: Int): Boolean {
        if (!held.containsKey(button)) return false
        held.remove(button)
        return true
    }

    /** True when no button is held. */
    fun isEmpty(): Boolean = held.isEmpty()

    /** Every held press, oldest first; the hold ends. */
    fun releaseAll(): List<E> {
        val presses = held.values.toList()
        held.clear()
        return presses
    }
}

/**
 * One HUD widget to draw this frame: its live [placement] (center/scale/visibility) and the
 * [widget] to render. The entry id comes from the placement so it stays in sync with the
 * widget's texture/persistence id.
 *
 * [editor] is the optional write side: when non-null, the widget can be moved/scaled/hidden/
 * removed in the generalized edit screen. Render-only widgets leave it null. The HUD host
 * ignores it; only the edit screen uses it.
 *
 * [configPanel] is the optional per-widget configuration affordance: when non-null, the focused
 * widget can open this panel via the edit screen's configure key. Widgets without one ignore the
 * key. The HUD host ignores it; only the edit screen uses it. Reachable only on entries that are
 * also focusable (i.e. supply an [editor]) — the edit screen only focuses editable entries.
 *
 * [cornerCelebration] false stops bounce mode's particle burst when this widget hits a corner; the
 * widget still bounces. The YouTube panel opts out (PBI 83), as nothing may draw over its video.
 *
 * [interactive] is the optional part of the widget that takes the mouse in the edit screen (clicks,
 * moves, releases) instead of focusing and dragging it; the rest of the widget drags as usual. The
 * YouTube panel sets it so its controls work in edit mode (PBI 83). The HUD host ignores it.
 */
class HudWidgetEntry(
    val placement: WidgetPlacement,
    val widget: Widget,
    val editor: PlacementEditor? = null,
    val configPanel: WidgetConfigPanel? = null,
    val cornerCelebration: Boolean = true,
    val interactive: InteractiveRegion? = null,
) {
    val id: String get() = placement.id
}

/**
 * A feature's contribution of HUD widgets. Called once per frame by [HudWidgetHost], so a
 * provider backed by a mutable collection (e.g. the GIF overlay list) reflects adds/removes
 * immediately without re-registering.
 */
fun interface HudWidgetProvider {
    fun entries(): List<HudWidgetEntry>
}

/**
 * Registry of HUD widget providers. Features register a [HudWidgetProvider]; the host pulls
 * the flattened entry list each frame. Registration is thread-safe (providers are typically
 * registered at client init).
 */
object HudWidgetRegistry {

    private val providers = CopyOnWriteArrayList<HudWidgetProvider>()

    /** Register a [provider] whose entries are drawn by the host every frame. */
    fun register(provider: HudWidgetProvider) {
        providers.add(provider)
    }

    /** All HUD widget entries contributed by every registered provider this frame. */
    fun entries(): List<HudWidgetEntry> = providers.flatMap { it.entries() }
}
