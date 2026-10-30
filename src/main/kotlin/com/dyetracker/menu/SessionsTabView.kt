package com.dyetracker.menu

import com.dyetracker.config.ConfigManager
import com.dyetracker.dyeprogress.DyeCatalog
import com.dyetracker.dyeprogress.DyeOption
import com.dyetracker.session.CurrentSession
import com.dyetracker.session.GrindSessions
import com.dyetracker.session.SessionHudFeature
import com.dyetracker.session.sessionHudLines
import com.dyetracker.ui.core.Rect
import com.dyetracker.ui.core.RenderContext
import com.dyetracker.ui.core.UiDraw
import com.dyetracker.ui.theme.UiTheme
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.TextColor
import net.minecraft.util.Util

/**
 * The in-game menu's Sessions tab (PBI 89) while one menu is open: whether the dye picker shows, its
 * search [query] and [picked] dye ids (in the order picked), a start or stop in flight, the last
 * start's [error], and the shown list's [scroll]. The picker's search field is a vanilla [EditBox],
 * a widget only while the picker is open; [addField] puts it on the screen and [removeField] takes
 * it off.
 *
 * A start or stop goes through [GrindSessions], whose chat messages still go to chat; a start's
 * reply also closes the picker, or shows its error in it when it failed.
 */
internal class SessionsTabModel(
    private val addField: (EditBox) -> Unit,
    private val removeField: (EditBox) -> Unit,
) {
    /** The dye picker is open (a running session still shows over it, [sessionsTabState]). */
    var picking = false
        private set

    /** The picked dye ids, in the order picked ([togglePick]). */
    var picked: List<String> = emptyList()
        private set

    /** The search field's text; the picker lists the dyes [DyeCatalog.filter] keeps for it. */
    var query = ""
        private set

    /** A start runs: the picker says Starting… and takes no clicks. */
    var starting = false
        private set

    /** A stop runs: the Stop button says Stopping… and takes no clicks. */
    var stopping = false
        private set

    /** The last start's failure, shown in the picker until the next start or the picker closes. */
    var error: String? = null
        private set

    /** Pixels the shown list (the running session's lines or the picker's dyes) is scrolled up by. */
    var scroll = 0

    /** The picker's search field while the picker is open, else null. */
    var field: EditBox? = null
        private set

    /** Open the picker with nothing picked, its search field empty. */
    fun openPicker(font: Font) {
        picking = true
        error = null
        scroll = 0
        val box = EditBox(font, 0, 0, 0, MenuLayout.SETTINGS_FIELD_HEIGHT, Component.literal(SEARCH_LABEL))
        box.setHint(Component.literal(SEARCH_HINT))
        box.setResponder { value ->
            query = value
            scroll = 0
        }
        box.visible = false // shown once [SessionsTabView.draw] places it
        field = box
        addField(box)
    }

    /** Close the picker, dropping its picks, search and error; a start in flight still lands. */
    fun closePicker() {
        picking = false
        picked = emptyList()
        query = ""
        error = null
        scroll = 0
        field?.let(removeField)
        field = null
    }

    /** Pick [dyeId], or unpick it when picked. */
    fun toggle(dyeId: String) {
        picked = togglePick(picked, dyeId)
    }

    /** Start a session on the [picked] dyes (none: no focus). */
    fun start() {
        starting = true
        error = null
        GrindSessions.start(picked) { message ->
            toChat(message)
            onStartReply(message)
        }
    }

    /** Stop the running session. A stop's summary is several messages; the first ends [stopping]. */
    fun stop() {
        stopping = true
        GrindSessions.stop { message ->
            toChat(message)
            stopping = false
        }
    }

    /**
     * A start's one reply: a failure (red) shows in the picker; anything else closes it, so the
     * session started, or the one already running (a 409 `SESSION_OPEN` loads it), shows instead.
     */
    private fun onStartReply(message: Component) {
        starting = false
        if (message.style.color == TextColor.fromLegacyFormat(ChatFormatting.RED)) error = message.string else closePicker()
    }

    /** [message] to the player's chat, as the `/dyetracker session` commands print it. */
    private fun toChat(message: Component) {
        Minecraft.getInstance().player?.sendSystemMessage(message)
    }

    private companion object {
        const val SEARCH_LABEL = "Search dyes"
        const val SEARCH_HINT = "Search dyes…"
    }
}

/**
 * Draws the in-game menu's Sessions tab below the header and takes its clicks and scrolls, for the
 * [SessionsTabState] of [GrindSessions.currentSession] (read once, so the detail and its counters
 * match): an unlinked player's link message, centred like the History tab's; the running session's
 * header ([sessionsRunningHeader], live) with a Stop button, over the session HUD widget's lines
 * ([sessionHudLines] without its own header) scrolling below; with none running a Start session
 * button; and the dye picker it opens: a search field, the picked count, Cancel and Start, then
 * every [DyeCatalog] dye the search keeps as a toggle row (the picked ones highlighted, with their
 * place in the pick order) scrolling below, and a failed start's error between them.
 */
internal object SessionsTabView {

    private const val NO_SESSION_TEXT = "No session running."
    private const val START_SESSION_LABEL = "Start session"
    private const val STOP_LABEL = "Stop"
    private const val STOPPING_LABEL = "Stopping…"
    private const val START_LABEL = "Start"
    private const val STARTING_LABEL = "Starting…"
    private const val CANCEL_LABEL = "Cancel"

    /** Before a picked row's place in the pick order: `#1`. */
    private const val PICK_ORDER_PREFIX = "#"

    /** [MenuPill.key]s of the tab's buttons. */
    private const val START_SESSION_KEY = "start-session"
    private const val STOP_KEY = "stop"
    private const val START_KEY = "start"
    private const val CANCEL_KEY = "cancel"

    /** The picker's search field's widest, in GUI pixels; narrower when the buttons need the room. */
    private const val SEARCH_FIELD_WIDTH = 160

    /** Vertical gap between the running session's lines, as on the session HUD widget. */
    private const val LINE_GAP = 3

    /** One of the tab's buttons: drawn and clickable while [active], else muted and ignored. */
    private data class TabButton(val pill: MenuPill, val active: Boolean)

    /**
     * Where the tab's parts sit: the [buttons] right-aligned on the top [row], the picker's search
     * [field] on its left, the picker's [errorY] line below the row, and the [viewport] of a list
     * [contentHeight] tall below that.
     */
    private data class Layout(
        val row: Rect,
        val buttons: List<TabButton>,
        val field: Rect?,
        val errorY: Int?,
        val viewport: Rect,
        val contentHeight: Int,
    )

    /** The tab in [area], for [model]; hover-styles the button under ([mouseX], [mouseY]). */
    fun draw(
        screen: DyeTrackerMenuScreen,
        context: GuiGraphicsExtractor,
        font: Font,
        model: SessionsTabModel,
        area: Rect,
        mouseX: Int,
        mouseY: Int,
    ) {
        val session = GrindSessions.currentSession
        val state = state(model, session)
        val running = session?.takeIf { state == SessionsTabState.RUNNING }
        val nowMs = System.currentTimeMillis()
        val lines = running?.let { bodyLines(it, nowMs) }.orEmpty()
        val options = if (state == SessionsTabState.PICKING) DyeCatalog.filter(model.query) else emptyList()
        val layout = layout(font, model, state, area, itemCount = if (running != null) lines.size else options.size)
        model.scroll = MenuLayout.clampScroll(model.scroll, layout.contentHeight, layout.viewport.height)
        placeField(screen, model, layout.field)
        if (state == SessionsTabState.UNLINKED) {
            screen.drawMessage(context, SESSIONS_NOT_LINKED_TEXT, UiTheme.Colors.TEXT_SUBTLE, area)
            return
        }
        for (button in layout.buttons) {
            val style = if (button.active) {
                if (button.pill.selected) DyeTrackerMenuScreen.PillStyle.SELECTED else DyeTrackerMenuScreen.PillStyle.UNSELECTED
            } else {
                DyeTrackerMenuScreen.PillStyle.INACTIVE
            }
            val hovered = button.active && button.pill.rect.contains(mouseX.toDouble(), mouseY.toDouble())
            screen.drawPill(context, button.pill, hovered, style)
        }
        val textLeft = layout.field?.let { it.right + MenuLayout.STRIP_ITEM_GAP } ?: layout.row.x
        val textRight = (layout.buttons.minOfOrNull { it.pill.rect.x } ?: layout.row.right) - MenuLayout.STRIP_ITEM_GAP
        val rowText = when (state) {
            SessionsTabState.RUNNING -> running?.let { sessionsRunningHeader(it.detail, nowMs) to UiTheme.Colors.TEXT_PRIMARY }
            SessionsTabState.IDLE -> NO_SESSION_TEXT to UiTheme.Colors.TEXT_SUBTLE
            SessionsTabState.PICKING -> pickedCountText(model.picked.size) to UiTheme.Colors.TEXT_SUBTLE
            SessionsTabState.UNLINKED -> null // drawn above
        }
        rowText?.let { (text, argb) ->
            val fitted = MenuCards.fitText(text, textRight - textLeft) { font.width(it) }
            UiDraw.drawText(context, font, fitted, textLeft, centredTextY(layout.row, font), argb)
        }
        val error = model.error
        if (layout.errorY != null && error != null) {
            val fitted = MenuCards.fitText(error, layout.row.width) { font.width(it) }
            UiDraw.drawText(context, font, fitted, layout.row.x, layout.errorY, UiTheme.Colors.STATUS_ERROR)
        }
        val viewport = layout.viewport
        when (state) {
            SessionsTabState.RUNNING -> screen.drawScrolled(context, viewport, layout.contentHeight, model.scroll) {
                for ((index, line) in lines.withIndex()) {
                    val y = viewport.y + index * lineStride(font) - model.scroll
                    UiDraw.drawText(context, font, line, viewport.x, y, UiTheme.Colors.TEXT_SECONDARY)
                }
            }
            SessionsTabState.PICKING -> {
                val renderCtx = RenderContext(context, Util.getMillis(), false)
                screen.drawScrolled(context, viewport, layout.contentHeight, model.scroll) {
                    for ((index, option) in options.withIndex()) {
                        val rowY = MenuLayout.historyRowY(viewport.y, index) - model.scroll
                        if (rowY >= viewport.bottom) break // rows run downwards, so every later one is below too
                        if (rowY + MenuLayout.HISTORY_ROW_HEIGHT <= viewport.y) continue
                        drawPickRow(screen, context, renderCtx, font, option, model.picked, viewport.x, rowY, viewport.right)
                    }
                }
            }
            SessionsTabState.IDLE, SessionsTabState.UNLINKED -> Unit
        }
    }

    /**
     * Runs the button or picker row at ([mouseX], [mouseY]) in [area]: Stop stops the running
     * session, Start session opens the picker, Cancel closes it, Start starts the session on the
     * picks, and a row toggles its dye. While a start or stop runs its buttons and the rows take no
     * clicks. Returns whether a button or row took the click.
     */
    fun click(font: Font, model: SessionsTabModel, area: Rect, mouseX: Double, mouseY: Double): Boolean {
        val session = GrindSessions.currentSession
        val state = state(model, session)
        if (state == SessionsTabState.UNLINKED) return false
        val options = if (state == SessionsTabState.PICKING) DyeCatalog.filter(model.query) else emptyList()
        // Only the picker's rows take clicks, so the running lines needn't be counted.
        val layout = layout(font, model, state, area, itemCount = options.size)
        val button = layout.buttons.firstOrNull { it.active && it.pill.rect.contains(mouseX, mouseY) }
        when (button?.pill?.key) {
            STOP_KEY -> model.stop()
            START_SESSION_KEY -> model.openPicker(font)
            CANCEL_KEY -> model.closePicker()
            START_KEY -> model.start()
            null -> {
                if (state != SessionsTabState.PICKING || model.starting) return false
                val index = MenuLayout.historyRowIndexAt(mouseX, mouseY, layout.viewport, options.size, model.scroll)
                    ?: return false
                model.toggle(options[index].dyeId)
            }
        }
        return true
    }

    /**
     * Scrolls the shown list (the running session's lines, the picker's rows) by [vertical] notches.
     * Returns whether a list shows.
     */
    fun scroll(font: Font, model: SessionsTabModel, area: Rect, vertical: Double): Boolean {
        val session = GrindSessions.currentSession
        val state = state(model, session)
        val itemCount = when (state) {
            SessionsTabState.RUNNING -> session?.let { bodyLines(it, System.currentTimeMillis()) }.orEmpty().size
            SessionsTabState.PICKING -> DyeCatalog.filter(model.query).size
            SessionsTabState.IDLE, SessionsTabState.UNLINKED -> return false // no list shows
        }
        val layout = layout(font, model, state, area, itemCount)
        model.scroll = MenuLayout.clampScroll(
            model.scroll - (vertical * MenuLayout.SCROLL_STEP).toInt(),
            layout.contentHeight,
            layout.viewport.height,
        )
        return true
    }

    /** [sessionsTabState] for the player's link, [session]'s detail and [model]'s picker. */
    private fun state(model: SessionsTabModel, session: CurrentSession?): SessionsTabState =
        sessionsTabState(ConfigManager.config.isLinked(), session?.detail, model.picking)

    /** The running [session]'s lines below the header: the HUD widget's, without its own header line. */
    private fun bodyLines(session: CurrentSession, nowMs: Long): List<String> =
        sessionHudLines(session.detail, nowMs, SessionHudFeature.live(session)).drop(1)

    /**
     * The tab's parts in [area] for [state]: its buttons right-aligned on the top row (Stop, Start
     * session, or Cancel then Start), the picker's search field at the row's left, the picker's error
     * line under the row, then the list of [itemCount] running lines or picker rows to the bottom of
     * [area].
     */
    private fun layout(font: Font, model: SessionsTabModel, state: SessionsTabState, area: Rect, itemCount: Int): Layout {
        val row = Rect(area.x, area.y, area.width, MenuLayout.PILL_HEIGHT)
        val buttons = when (state) {
            SessionsTabState.UNLINKED -> emptyList()
            SessionsTabState.RUNNING -> listOf(
                button(font, STOP_KEY, if (model.stopping) STOPPING_LABEL else STOP_LABEL, primary = false, active = !model.stopping),
            )
            SessionsTabState.IDLE -> listOf(button(font, START_SESSION_KEY, START_SESSION_LABEL, primary = true, active = true))
            SessionsTabState.PICKING -> listOf(
                button(font, CANCEL_KEY, CANCEL_LABEL, primary = false, active = !model.starting),
                button(font, START_KEY, if (model.starting) STARTING_LABEL else START_LABEL, primary = true, active = !model.starting),
            )
        }
        val placed = alignRight(buttons, row)
        val buttonsLeft = placed.minOfOrNull { it.pill.rect.x } ?: row.right
        val field = if (state == SessionsTabState.PICKING) {
            Rect(row.x, row.y, minOf(SEARCH_FIELD_WIDTH, buttonsLeft - MenuLayout.STRIP_ITEM_GAP - row.x), MenuLayout.PILL_HEIGHT)
        } else {
            null
        }
        var listTop = row.bottom + MenuLayout.STRIP_GAP
        val errorY = if (state == SessionsTabState.PICKING && model.error != null) listTop else null
        if (errorY != null) listTop += font.lineHeight + MenuLayout.TEXT_GAP
        val contentHeight = when (state) {
            SessionsTabState.RUNNING -> itemCount * lineStride(font)
            SessionsTabState.PICKING -> MenuLayout.historyRowY(listTop, itemCount) - listTop
            SessionsTabState.IDLE, SessionsTabState.UNLINKED -> 0
        }
        return Layout(row, placed, field, errorY, Rect(area.x, listTop, area.width, area.bottom - listTop), contentHeight)
    }

    /** An unplaced button showing [label]; a [primary] one is drawn like a selected pill. */
    private fun button(font: Font, key: String, label: String, primary: Boolean, active: Boolean): TabButton =
        TabButton(MenuPill(key, label, Rect(0, 0, pillWidth(label) { font.width(it) }, MenuLayout.PILL_HEIGHT), primary), active)

    /** [buttons] in their order, ending at [row]'s right, [MenuLayout.PILL_GAP] apart. */
    private fun alignRight(buttons: List<TabButton>, row: Rect): List<TabButton> {
        var right = row.right
        return buttons.asReversed().map { button ->
            val rect = button.pill.rect
            val placed = button.copy(pill = button.pill.copy(rect = Rect(right - rect.width, row.y, rect.width, rect.height)))
            right -= rect.width + MenuLayout.PILL_GAP
            placed
        }.asReversed()
    }

    /** How far apart the running session's lines are. */
    private fun lineStride(font: Font): Int = font.lineHeight + LINE_GAP

    /** The top of one text line centred in [row]. */
    private fun centredTextY(row: Rect, font: Font): Int = row.y + (row.height - font.lineHeight) / 2

    /**
     * Puts the picker's search field at [rect], shown; with no [rect] (no picker shows) or no room
     * it is hidden, so it takes no clicks, and unfocused, so keys stop going to it.
     */
    private fun placeField(screen: DyeTrackerMenuScreen, model: SessionsTabModel, rect: Rect?) {
        val field = model.field ?: return
        if (rect == null || rect.width <= 0) {
            field.visible = false
            if (field.isFocused) screen.setFocused(null)
            return
        }
        field.visible = true
        field.setX(rect.x)
        field.setY(rect.y)
        field.setWidth(rect.width)
    }

    /**
     * One dye's toggle row with its top at [y] between [left] and [right], as the History tab draws
     * a row: on a card when picked, with its place in [picked] right-aligned; the icon box, then the
     * dye's name fitted before it, both centred on the box.
     */
    private fun drawPickRow(
        screen: DyeTrackerMenuScreen,
        context: GuiGraphicsExtractor,
        renderCtx: RenderContext,
        font: Font,
        option: DyeOption,
        picked: List<String>,
        left: Int,
        y: Int,
        right: Int,
    ) {
        val place = picked.indexOf(option.dyeId)
        val textY = y + (MenuLayout.ICON_BOX - font.lineHeight) / 2
        var textRight = right
        if (place >= 0) {
            UiDraw.filledBox(
                context,
                left,
                y,
                right - left,
                MenuLayout.ICON_BOX,
                UiTheme.Colors.CARD_BACKGROUND,
                UiTheme.Colors.PILL_HOVER_BORDER,
            )
            val order = "$PICK_ORDER_PREFIX${place + 1}"
            textRight = right - MenuLayout.CARD_PADDING - font.width(order)
            UiDraw.drawText(context, font, order, textRight, textY, UiTheme.Colors.ACCENT_SECONDARY)
        }
        screen.drawIconBox(context, renderCtx, option.dyeId, left, y)
        val textX = left + MenuLayout.ICON_BOX + MenuLayout.TEXT_GAP
        val name = MenuCards.fitText(option.displayName, textRight - MenuLayout.TEXT_GAP - textX) { font.width(it) }
        UiDraw.drawText(context, font, name, textX, textY, UiTheme.Colors.TEXT_PRIMARY)
    }
}
