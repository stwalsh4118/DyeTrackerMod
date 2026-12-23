package com.dyetracker.ui.edit

import com.dyetracker.client.showScreen
import com.dyetracker.ui.core.HorizontalAlignment
import com.dyetracker.ui.core.PlacementEditor
import com.dyetracker.ui.core.Rect
import com.dyetracker.ui.core.RenderContext
import com.dyetracker.ui.core.UiDraw
import com.dyetracker.ui.hud.HeldButtons
import com.dyetracker.ui.hud.HudWidgetEntry
import com.dyetracker.ui.hud.HudWidgetHost
import com.dyetracker.ui.hud.HudWidgetRegistry
import com.dyetracker.ui.hud.InteractiveRegion
import com.dyetracker.ui.theme.UiTheme
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.Minecraft
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Renderable
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.client.gui.narration.NarratableEntry
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.components.Button
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import net.minecraft.util.Util
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Screen point ([mouseX], [mouseY]) in the own GUI pixels of a widget drawn at [rect] with placement [scale]. */
internal fun toWidgetLocal(rect: Rect, scale: Float, mouseX: Double, mouseY: Double): Pair<Double, Double> =
    (mouseX - rect.x) / scale to (mouseY - rect.y) / scale

/**
 * The widget-local point of screen point ([mouseX], [mouseY]) when it lands in [area] (inclusive
 * edges) of a widget drawn at [rect] with placement [scale]; null when outside or [area] is empty.
 */
internal fun regionHit(rect: Rect, scale: Float, area: Rect, mouseX: Double, mouseY: Double): Pair<Double, Double>? {
    if (area.width <= 0 || area.height <= 0) return null
    val local = toWidgetLocal(rect, scale, mouseX, mouseY)
    return local.takeIf { area.contains(it.first, it.second) }
}

/**
 * Widget-agnostic edit mode for HUD widgets. Renders every editable widget registered via
 * [HudWidgetRegistry] on a dimmed backdrop and lets the player focus one (click), drag to move,
 * scroll to scale (Shift = fine), toggle visibility (`E`), and remove (`Delete`/`Backspace`).
 * `ESC` saves and exits. Mutations go through each widget's feature-supplied [PlacementEditor];
 * the screen knows nothing feature-specific.
 *
 * Per-feature affordances (e.g. the GIF "+ Add overlay" panel) are contributed as
 * [EditScreenAction]s: while no action is active the screen shows a toolbar button per action;
 * activating one hands part of the screen to it until it finishes or is dismissed.
 *
 * Positions are fractions of the scaled-window size so they survive resolution changes; drag
 * deltas are converted to fractional via the current screen size. Drag/scale use the transient
 * update path and flush once on release/close; visibility/delete persist immediately.
 *
 * An entry with an [InteractiveRegion] takes the mouse inside its area instead (PBI 83): a press
 * there focuses the entry and goes to the region, and so do the moves while it is held, any other
 * button pressed meanwhile, and each held button's release. The widget does not move. The press
 * ends once every held button is released ([HeldButtons]). Hovering the area forwards moves too, plus one move outside it on the
 * way out. The rest of the widget drags as usual; scroll and keys are unchanged.
 */
class WidgetEditScreen : Screen(Component.literal(TITLE)) {

    private var focusedId: String? = null

    /** The editor whose transient changes are buffered and need flushing on release/close. */
    private var dirtyEditor: PlacementEditor? = null

    /** The currently-open per-feature action panel, or null in normal editing mode. */
    private var activeAction: EditScreenAction? = null

    /** The region a mouse press went to, until every button pressed on it is released. */
    private var pressedRegion: PressedRegion? = null

    /** The region the mouse is over, sent one move outside its area when the mouse leaves it. */
    private var hoveredRegion: HoveredRegion? = null

    override fun init() {
        super.init()
        val action = activeAction
        if (action == null) {
            buildToolbar()
        } else {
            action.onActivate(this)
        }
    }

    /** One toolbar button per registered action (top-right, stacked). Shown in normal mode. */
    private fun buildToolbar() {
        var buttonY = TOOLBAR_TOP_PX
        for (action in EditScreenActionRegistry.all()) {
            val button = Button.builder(Component.literal(action.label)) { activateAction(action) }
                .bounds(width - TOOLBAR_BUTTON_WIDTH - TOOLBAR_MARGIN_PX, buttonY, TOOLBAR_BUTTON_WIDTH, CONTROL_HEIGHT_PX)
                .build()
            addRenderableWidget(button)
            buttonY += CONTROL_HEIGHT_PX + TOOLBAR_GAP_PX
        }
    }

    private fun activateAction(action: EditScreenAction) {
        activeAction = action
        rebuildWidgets()
    }

    /** Dismiss the active action (cancel its work) and return to normal editing. */
    private fun dismissActiveAction() {
        activeAction?.onDismiss()
        activeAction = null
        rebuildWidgets()
    }

    /**
     * Finish the active action successfully; optionally focus a (newly-created) widget by id.
     * Called by an action when its work completes (e.g. a new overlay was added).
     */
    fun finishActiveAction(focusWidgetId: String?) {
        if (focusWidgetId != null) focusedId = focusWidgetId
        dismissActiveAction()
    }

    /** Add a panel widget (button/text field) — public bridge to the protected Screen API. */
    fun <T> addActionWidget(widget: T): T where T : GuiEventListener, T : Renderable, T : NarratableEntry =
        addRenderableWidget(widget)

    /** Set initial keyboard focus to [element] — public bridge to the protected Screen API. */
    fun focusInitial(element: GuiEventListener) = setInitialFocus(element)

    private fun editableEntries(): List<HudWidgetEntry> =
        HudWidgetRegistry.entries().filter { it.editor != null }

    private fun focusedEntry(): HudWidgetEntry? =
        focusedId?.let { id -> editableEntries().find { it.id == id } }

    /** The top-most editable entry whose rect contains ([mx], [my]), with that rect. */
    private fun topEntryAt(mx: Double, my: Double): Pair<HudWidgetEntry, Rect>? {
        // Top-down z-order: later entries draw last (on top), so reverse to match what's seen.
        val entries = editableEntries()
        for (i in entries.indices.reversed()) {
            val entry = entries[i]
            // Hidden widgets stay clickable so they can be re-enabled.
            val rect = HudWidgetHost.boundsOf(entry, width, height) ?: continue
            if (rect.contains(mx, my)) return entry to rect
        }
        return null
    }

    /** The top-most entry at ([mx], [my]) when the point is inside its interactive area, with the local point. */
    private fun regionAt(mx: Double, my: Double): HoveredRegion? {
        val (entry, rect) = topEntryAt(mx, my) ?: return null
        val region = entry.interactive ?: return null
        val local = regionHit(rect, entry.placement.scale, region.area(), mx, my) ?: return null
        return HoveredRegion(entry.id, region, local)
    }

    /** ([mx], [my]) in [entryId]'s widget-local pixels, or null when the entry is gone or has no size. */
    private fun localPointOf(entryId: String, mx: Double, my: Double): Pair<Double, Double>? {
        val entry = editableEntries().find { it.id == entryId } ?: return null
        val rect = HudWidgetHost.boundsOf(entry, width, height) ?: return null
        return toWidgetLocal(rect, entry.placement.scale, mx, my)
    }

    override fun extractBackground(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractBackground(context, mouseX, mouseY, delta)
        // TODO(PBI-52): the UiDraw/HudWidgetHost draw calls below are no-ops on 26.1 until the real
        // GuiGraphicsExtractor render lands (PBI-51 task 51-8 stub) — the structure is preserved.
        UiDraw.fillRect(context, 0, 0, width, height, UiTheme.Colors.BACKDROP)

        // Live widgets animate in edit mode (paused = false), like the rest of the HUD.
        val renderCtx = RenderContext(context, Util.getMillis(), paused = false)
        var focusedRect: com.dyetracker.ui.core.Rect? = null
        for (entry in editableEntries()) {
            val rect = HudWidgetHost.boundsOf(entry, width, height) ?: continue
            HudWidgetHost.drawEntryWidget(renderCtx, entry, rect)
            if (!entry.placement.visible) {
                UiDraw.fillRect(context, rect.x, rect.y, rect.width, rect.height, UiTheme.Colors.HIDDEN_DIM)
                UiDraw.fillRect(context, rect.x, rect.y + rect.height / 2, rect.width, 1, UiTheme.Colors.STRIKETHROUGH)
            }
            if (entry.id == focusedId) focusedRect = rect
        }

        focusedRect?.let { rect ->
            UiDraw.strokeRect(context, rect.x - 1, rect.y - 1, rect.width + 2, rect.height + 2, UiTheme.Colors.FOCUS_BORDER)
            UiDraw.drawText(
                context,
                font,
                "[$focusedId]",
                rect.x + LABEL_MARGIN_PX,
                rect.y + LABEL_MARGIN_PX,
                UiTheme.Colors.TEXT_PRIMARY,
            )
        }

        activeAction?.renderBackground(this, context)
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        // TODO(PBI-52): the UiDraw banner/foreground draw below is a no-op on 26.1 until the real
        // GuiGraphicsExtractor render lands (PBI-51 task 51-8 stub) — the structure is preserved.
        UiDraw.drawText(
            context,
            font,
            INSTRUCTION_BANNER,
            0,
            BANNER_TOP_PX,
            UiTheme.Colors.TEXT_PRIMARY,
            shadow = true,
            availableWidth = width,
            alignment = HorizontalAlignment.CENTER,
        )
        activeAction?.renderForeground(this, context)
    }

    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        if (super.mouseClicked(click, doubled)) return true
        if (activeAction != null) return false
        if (pressRegion(click, doubled)) return true
        if (click.button() != InputConstants.MOUSE_BUTTON_LEFT) return false
        focusedId = topEntryAt(click.x(), click.y())?.first?.id
        return true
    }

    /**
     * Send [click] (any button) to the interactive region under it and focus its entry; false when
     * there is none. While a press is held, the click goes to that region wherever the mouse is, and
     * the press stays until this button is released too.
     */
    private fun pressRegion(click: MouseButtonEvent, doubled: Boolean): Boolean {
        val held = pressedRegion
        if (held != null) {
            val local = localPointOf(held.entryId, click.x(), click.y()) ?: held.lastLocal
            held.lastLocal = local
            held.buttons.press(click.button(), click)
            held.region.mouseClicked(local.first, local.second, click, doubled)
            return true
        }
        val hit = regionAt(click.x(), click.y()) ?: return false
        focusedId = hit.entryId
        val pressed = PressedRegion(hit.entryId, hit.region, hit.local)
        pressed.buttons.press(click.button(), click)
        pressedRegion = pressed
        hit.region.mouseClicked(hit.local.first, hit.local.second, click, doubled)
        return true
    }

    override fun mouseDragged(click: MouseButtonEvent, deltaX: Double, deltaY: Double): Boolean {
        val pressed = pressedRegion
        if (pressed != null) {
            // A move with the button held is a drag to the browser (e.g. scrubbing); the widget stays put.
            val local = localPointOf(pressed.entryId, click.x(), click.y()) ?: return true
            pressed.lastLocal = local
            pressed.region.mouseMoved(local.first, local.second)
            return true
        }
        if (activeAction != null) return super.mouseDragged(click, deltaX, deltaY)
        if (click.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseDragged(click, deltaX, deltaY)
        val entry = focusedEntry() ?: return super.mouseDragged(click, deltaX, deltaY)
        val editor = entry.editor ?: return super.mouseDragged(click, deltaX, deltaY)
        val p = entry.placement
        val newX = clamp(p.x + (deltaX / width).toFloat(), POSITION_MIN, POSITION_MAX)
        val newY = clamp(p.y + (deltaY / height).toFloat(), POSITION_MIN, POSITION_MAX)
        // Transient — flushed on mouseReleased / close() to avoid a disk write per drag tick.
        editor.setPlacementTransient(entry.id, newX, newY, p.scale)
        dirtyEditor = editor
        return true
    }

    override fun mouseReleased(click: MouseButtonEvent): Boolean {
        val pressed = pressedRegion
        if (pressed != null && pressed.buttons.release(click.button())) {
            // A held button's release goes to the region wherever the mouse is, so the browser never
            // keeps a button held; the press ends with the last one.
            val local = localPointOf(pressed.entryId, click.x(), click.y()) ?: pressed.lastLocal
            if (pressed.buttons.isEmpty()) pressedRegion = null
            pressed.region.mouseReleased(local.first, local.second, click)
        }
        if (click.button() == InputConstants.MOUSE_BUTTON_LEFT) flushDirty()
        return super.mouseReleased(click)
    }

    override fun mouseMoved(mouseX: Double, mouseY: Double) {
        // While a press is held, mouseDragged forwards the moves.
        if (pressedRegion == null) hoverRegion(mouseX, mouseY)
        super.mouseMoved(mouseX, mouseY)
    }

    /** Forward a move to the region under the mouse; on leaving one, send it one move outside its area. */
    private fun hoverRegion(mx: Double, my: Double) {
        val target = if (activeAction == null) regionAt(mx, my) else null
        val previous = hoveredRegion
        if (previous != null && previous.entryId != target?.entryId) {
            hoveredRegion = null
            val outside = localPointOf(previous.entryId, mx, my)
            if (outside != null) previous.region.mouseMoved(outside.first, outside.second)
        }
        if (target != null) {
            hoveredRegion = target
            target.region.mouseMoved(target.local.first, target.local.second)
        }
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontal: Double, vertical: Double): Boolean {
        if (activeAction != null) return super.mouseScrolled(mouseX, mouseY, horizontal, vertical)
        if (vertical == 0.0) return false
        val entry = focusedEntry() ?: return super.mouseScrolled(mouseX, mouseY, horizontal, vertical)
        val editor = entry.editor ?: return super.mouseScrolled(mouseX, mouseY, horizontal, vertical)
        val base = if (Minecraft.getInstance().hasShiftDown()) SCALE_STEP_FINE else SCALE_STEP_COARSE
        val factor = base.pow(vertical.toFloat())
        val p = entry.placement
        val newScale = clamp(p.scale * factor, SCALE_MIN, SCALE_MAX)
        // Transient + flush so a fast scroll burst hits disk once, not once per tick.
        editor.setPlacementTransient(entry.id, p.x, p.y, newScale)
        editor.flush()
        dirtyEditor = null
        return true
    }

    override fun keyPressed(input: KeyEvent): Boolean {
        val key = input.key()

        // ESC is scoped: in an action it dismisses the panel; otherwise it closes the screen.
        if (key == InputConstants.KEY_ESCAPE) {
            if (activeAction != null) {
                dismissActiveAction()
                return true
            }
            onClose()
            return true
        }

        val action = activeAction
        if (action != null) {
            if (action.keyPressed(this, key)) return true
            return super.keyPressed(input)
        }

        when (key) {
            InputConstants.KEY_DELETE, InputConstants.KEY_BACKSPACE -> {
                val entry = focusedEntry() ?: return super.keyPressed(input)
                entry.editor?.remove(entry.id)
                focusedId = null
                return true
            }
            InputConstants.KEY_E -> {
                val entry = focusedEntry() ?: return super.keyPressed(input)
                entry.editor?.setVisible(entry.id, !entry.placement.visible)
                return true
            }
            InputConstants.KEY_C -> {
                val entry = focusedEntry() ?: return super.keyPressed(input)
                val panel = entry.configPanel ?: return super.keyPressed(input)
                activateAction(ConfigPanelAction(panel, entry.id))
                return true
            }
        }
        return super.keyPressed(input)
    }

    override fun isPauseScreen(): Boolean = false

    override fun removed() {
        // Buttons still held when the screen goes (e.g. Esc mid-drag) get their releases, so the
        // region lets go of the mouse and anything it took for the press.
        pressedRegion?.let { pressed ->
            pressedRegion = null
            for (click in pressed.buttons.releaseAll()) {
                pressed.region.mouseReleased(pressed.lastLocal.first, pressed.lastLocal.second, click)
            }
        }
        hoveredRegion = null
        super.removed()
    }

    override fun onClose() {
        // Dismiss any active action so its worker thread does not outlive the screen, then
        // flush buffered drag/scale changes.
        activeAction?.onDismiss()
        activeAction = null
        flushDirty()
        Minecraft.getInstance()?.showScreen(null)
    }

    private fun flushDirty() {
        dirtyEditor?.flush()
        dirtyEditor = null
    }

    private fun clamp(value: Float, lo: Float, hi: Float): Float = max(lo, min(hi, value))

    /** An entry's [region] under the mouse at widget-local point [local]. */
    private class HoveredRegion(val entryId: String, val region: InteractiveRegion, val local: Pair<Double, Double>)

    /** A press on [entryId]'s [region]: its held [buttons], and the last widget-local point forwarded. */
    private class PressedRegion(
        val entryId: String,
        val region: InteractiveRegion,
        var lastLocal: Pair<Double, Double>,
    ) {
        val buttons = HeldButtons<MouseButtonEvent>()
    }

    /**
     * Adapts a focused widget's [WidgetConfigPanel] (bound to [widgetId]) onto the existing modal
     * [EditScreenAction] path, so the per-widget config panel reuses the same activate / render /
     * key / ESC-dismiss plumbing as the toolbar actions. Never registered in
     * [EditScreenActionRegistry], so its empty [label] is never shown.
     */
    private class ConfigPanelAction(
        private val panel: WidgetConfigPanel,
        private val widgetId: String,
    ) : EditScreenAction {
        // Never registered as a toolbar action, so this label is only a sensible fallback.
        override val label: String = "Configure"

        override fun onActivate(screen: WidgetEditScreen) = panel.onActivate(screen, widgetId)

        override fun onDismiss() = panel.onDismiss()

        override fun renderBackground(screen: WidgetEditScreen, context: GuiGraphicsExtractor) =
            panel.renderBackground(screen, context)

        override fun renderForeground(screen: WidgetEditScreen, context: GuiGraphicsExtractor) =
            panel.renderForeground(screen, context)

        override fun keyPressed(screen: WidgetEditScreen, keyCode: Int): Boolean =
            panel.keyPressed(screen, keyCode)
    }

    companion object {
        private const val TITLE = "DyeTracker — Edit HUD"
        private const val INSTRUCTION_BANNER =
            "Drag to move • Scroll to scale • Shift+Scroll = fine • Del to remove • E to toggle visibility • C to configure • ESC to save"
        private const val BANNER_TOP_PX = 6
        private const val LABEL_MARGIN_PX = 2
        private const val POSITION_MIN = 0.05f
        private const val POSITION_MAX = 0.95f
        private const val SCALE_MIN = 0.1f
        private const val SCALE_MAX = 5.0f
        private const val SCALE_STEP_COARSE = 1.1f
        private const val SCALE_STEP_FINE = 1.02f

        // Toolbar layout (top-right, below the instruction banner).
        private const val TOOLBAR_TOP_PX = 20
        private const val TOOLBAR_MARGIN_PX = 6
        private const val TOOLBAR_GAP_PX = 4
        private const val TOOLBAR_BUTTON_WIDTH = 100
        private const val CONTROL_HEIGHT_PX = 20
    }
}
