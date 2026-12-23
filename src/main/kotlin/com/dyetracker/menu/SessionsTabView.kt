package com.dyetracker.menu

import com.dyetracker.api.ApiClient
import com.dyetracker.api.SessionDetail
import com.dyetracker.api.SessionListResponse
import com.dyetracker.api.SessionSummary
import com.dyetracker.config.ConfigManager
import com.dyetracker.dyeprogress.DyeCatalog
import com.dyetracker.dyeprogress.DyeOption
import com.dyetracker.session.CurrentSession
import com.dyetracker.session.GrindSessions
import com.dyetracker.session.SESSION_FOCUS_DYES
import com.dyetracker.session.SESSION_STATUS_FINALIZING
import com.dyetracker.session.SessionHudFeature
import com.dyetracker.session.sessionHudLines
import com.dyetracker.ui.core.HorizontalAlignment
import com.dyetracker.ui.core.Rect
import com.dyetracker.ui.core.RenderContext
import com.dyetracker.ui.core.UiDraw
import com.dyetracker.ui.theme.UiTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.TextColor
import net.minecraft.util.Util
import java.net.HttpURLConnection
import java.time.ZoneId
import kotlin.math.floor

/**
 * The in-game menu's Sessions tab (PBI 89) while one menu is open: whether the dye picker shows, its
 * search [query] and [picked] dye ids (in the order picked), a start or stop in flight, the last
 * start's [error], and the shown list's [scroll]. The picker's search field is a vanilla [EditBox],
 * a widget only while the picker is open; [addField] puts it on the screen and [removeField] takes
 * it off.
 *
 * A start or stop goes through [GrindSessions], whose chat messages still go to chat; a start's
 * reply also closes the picker, or shows its error in it when it failed.
 *
 * Below the running session or Start button the tab lists the player's past sessions (89-11),
 * fetched a page at a time on [scope] with each result handed to [post] (the render thread): the
 * first page through a [TabFetch] cached in [SESSIONS_CACHE], fetched again when the tab opens
 * ([refreshPast]) and after a stop or a delete; later pages on Load more ([loadMore]). A row opens
 * that session's detail ([openDetail]) in place of the list until Back ([closeDetail]), with its
 * `Also gained` toggle and a two-click Delete ([clickDelete]). Results posted after [close] are
 * dropped.
 */
internal class SessionsTabModel(
    private val scope: CoroutineScope,
    private val post: (() -> Unit) -> Unit,
    private val addField: (EditBox) -> Unit,
    private val removeField: (EditBox) -> Unit,
) {
    /** The dye picker is open (a running session still shows over it, [sessionsTabState]). */
    var picking = false
        private set

    /** The picked dye ids, in the order picked ([togglePick]). */
    var picked: List<String> = emptyList()
        private set

    /** The search field's text; the picker lists the [SESSION_FOCUS_DYES] [DyeCatalog.filter] keeps for it. */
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

    /** The past sessions' first page; [refreshPast] fetches it again. */
    private val pastFetch = TabFetch<SessionListResponse>(
        scope,
        post,
        shownProfileId = { PAST_SESSIONS_KEY },
        cache = SESSIONS_CACHE,
    )

    /** The pages Load more added after the first, oldest last; dropped by [refreshPast]. */
    private var morePages: List<SessionListResponse> = emptyList()

    /** Bumped by [refreshPast]; a Load more result from before it is dropped. */
    private var moreRequest = 0

    /** A Load more runs: its row says Loading… and takes no clicks. */
    var loadingMore = false
        private set

    /** The last Load more's failure, shown in its row until the next Load more or refresh. */
    var moreError: String? = null
        private set

    /** The session whose detail shows in place of the list, else null. */
    var detailId: Long? = null
        private set

    /** The shown session's detail, keyed by its id; a result for a session no longer shown is cleared. */
    private val detailFetch = TabFetch<SessionDetail>(
        scope,
        post,
        shownProfileId = { detailId?.toString() },
        cache = SessionCache(),
    )

    /** The detail's `Also gained` toggle is open. */
    var alsoExpanded = false
        private set

    /** Pixels the detail's lines are scrolled up by; apart from the list's [scroll]. */
    var detailScroll = 0

    /** When the detail's Delete was first clicked ([deleteConfirmPending]); null while disarmed. */
    var deleteArmedAtMs: Long? = null
        private set

    /** A delete runs: Delete says Deleting… and takes no clicks. */
    var deleting = false
        private set

    /** The last delete's failure, shown under the detail's header until it is left or deleted again. */
    var deleteError: String? = null
        private set

    /** Set by [close]; a delete or Load more result posted afterwards is dropped. */
    private var closed = false

    /** The past sessions' first page as last fetched: null before the first fetch. */
    val pastState: FetchState<SessionListResponse>?
        get() = pastFetch.stateFor(PAST_SESSIONS_KEY)

    /** The past sessions to list, newest first: every loaded page's ([listedSessions]); empty until loaded. */
    val pastSessions: List<SessionSummary>
        get() {
            val first = pastFetch.loadedFor(PAST_SESSIONS_KEY) ?: return emptyList()
            return listedSessions((listOf(first) + morePages).flatMap { it.sessions })
        }

    /** The `before` of the page after the last loaded one; null on the last page or until loaded. */
    val nextBefore: Long?
        get() = (morePages.lastOrNull() ?: pastFetch.loadedFor(PAST_SESSIONS_KEY))?.nextBefore

    /** The shown session's detail as last fetched: null without a detail shown. */
    val detailState: FetchState<SessionDetail>?
        get() = detailId?.let { detailFetch.stateFor(it.toString()) }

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

    /**
     * Stop the running session. A stop's summary is several messages; the first ends [stopping]
     * and fetches the past sessions again, so the stopped one is listed.
     */
    fun stop() {
        stopping = true
        GrindSessions.stop { message ->
            toChat(message)
            if (stopping) refreshPast()
            stopping = false
        }
    }

    /**
     * Fetch the past sessions' first page again, its cached list showing meanwhile, and drop the
     * pages Load more added. Linked players only: an unlinked player sees the link message.
     */
    fun refreshPast() {
        if (!ConfigManager.config.isLinked()) return
        morePages = emptyList()
        moreRequest++
        loadingMore = false
        moreError = null
        pastFetch.fetch(accountKey(), PAST_SESSIONS_KEY, { ApiClient.fetchSessions(null) })
    }

    /** Fetch the page after the last loaded one ([nextBefore]) and list it below; none while one runs. */
    fun loadMore() {
        val before = nextBefore ?: return
        if (loadingMore) return
        loadingMore = true
        moreError = null
        val myRequest = moreRequest
        scope.launch {
            val result = callCatching { ApiClient.fetchSessions(before) }
            post {
                if (closed || myRequest != moreRequest) return@post
                loadingMore = false
                when (result) {
                    is ApiClient.ApiResult.Success -> morePages = morePages + result.data
                    is ApiClient.ApiResult.Error -> moreError = result.message
                }
            }
        }
    }

    /** Show session [id]'s detail in place of the list, its toggle closed and Delete disarmed. */
    fun openDetail(id: Long) {
        detailId = id
        alsoExpanded = false
        detailScroll = 0
        deleteArmedAtMs = null
        deleteError = null
        detailFetch.fetch(accountKey(), id.toString(), { ApiClient.fetchSession(id) })
    }

    /** Back to the list: the detail closes and its Delete disarms. A delete in flight still lands. */
    fun closeDetail() {
        detailId = null
        deleteArmedAtMs = null
        deleteError = null
    }

    /** Open or close the detail's `Also gained` toggle. */
    fun toggleAlso() {
        alsoExpanded = !alsoExpanded
    }

    /**
     * The detail's Delete clicked at [nowMs]: the first click arms it ([deleteConfirmPending]); a
     * second click while armed deletes the session. The second half of a [doubled] click never
     * deletes, so the armed label shows before it can.
     */
    fun clickDelete(nowMs: Long, doubled: Boolean) {
        val id = detailId ?: return
        if (deleting) return
        if (!deleteConfirmPending(deleteArmedAtMs, nowMs)) {
            deleteArmedAtMs = nowMs
            return
        }
        if (doubled) return
        deleteArmedAtMs = null
        delete(id)
    }

    /**
     * Delete session [id]: once deleted (a 404 means it already was) it is dropped from the loaded
     * pages ([dropDeleted]) and the list shows again, fetched again; a failure shows under the
     * detail's header.
     */
    private fun delete(id: Long) {
        deleting = true
        deleteError = null
        scope.launch {
            val result = callCatching { ApiClient.deleteSession(id) }
            post {
                if (closed) return@post
                deleting = false
                val failure = (result as? ApiClient.ApiResult.Error)?.takeIf { it.statusCode != HttpURLConnection.HTTP_NOT_FOUND }
                if (failure == null) {
                    if (detailId == id) closeDetail()
                    dropDeleted(id)
                    refreshPast()
                } else if (detailId == id) {
                    deleteError = "$DELETE_FAILED_PREFIX${failure.message}"
                }
            }
        }
    }

    /**
     * Drop the deleted session [id] from the cached first page ([SESSIONS_CACHE], which the refetch
     * shows meanwhile and keeps if it fails) and from the Load more pages, so no dead row is left.
     */
    private fun dropDeleted(id: Long) {
        val account = accountKey()
        SESSIONS_CACHE.get(account, PAST_SESSIONS_KEY)?.let { cached ->
            SESSIONS_CACHE.put(account, PAST_SESSIONS_KEY, withoutSession(cached.value, id), cached.fetchedAtMs)
        }
        morePages = morePages.map { withoutSession(it, id) }
    }

    /** Drops every result posted from now on (the screen closed). */
    fun close() {
        closed = true
        pastFetch.close()
        detailFetch.close()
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

    /** The linked account the past sessions are cached for: sessions are the account's, not a profile's. */
    private fun accountKey(): String = ConfigManager.config.linkedUuid

    private companion object {
        const val SEARCH_LABEL = "Search dyes"
        const val SEARCH_HINT = "Search dyes…"
        const val DELETE_FAILED_PREFIX = "Couldn't delete the session: "
    }
}

/**
 * Draws the in-game menu's Sessions tab below the header and takes its clicks and scrolls, for the
 * [SessionsTabState] of [GrindSessions.currentSession] (read once, so the detail and its counters
 * match): an unlinked player's link message, centred like the History tab's; the running session's
 * header ([sessionsRunningHeader], live) with a Stop button, over the session HUD widget's lines
 * ([sessionHudLines] without its own header) scrolling below; with none running a Start session
 * button; and the dye picker it opens: a search field, the picked count, Cancel and Start, then
 * every dye a session can focus ([SESSION_FOCUS_DYES]) the search keeps as a toggle row (the
 * picked ones highlighted, with their place in the pick order) scrolling below, and a failed
 * start's error between them.
 *
 * Below the running session's lines or the Start session button, in the same scrolling list, the
 * past sessions (89-11): a heading, then a row per session ([sessionRowText], a finalizing one
 * tagged) and a Load more row while older ones are left, or what the list says instead (loading, a
 * failure, none yet). A row opens that session's detail in place of the tab: its header
 * ([sessionDetailHeader]) with Back and Delete, a Finalizing note, and its lines ([detailSections])
 * scrolling below, those after the focus dyes folded under an `Also gained` toggle.
 */
internal object SessionsTabView {

    private const val NO_SESSION_TEXT = "No session running."
    private const val START_SESSION_LABEL = "Start session"
    private const val STOP_LABEL = "Stop"
    private const val STOPPING_LABEL = "Stopping…"
    private const val START_LABEL = "Start"
    private const val STARTING_LABEL = "Starting…"
    private const val CANCEL_LABEL = "Cancel"

    private const val PAST_HEADING = "Past sessions"
    private const val PAST_LOADING_TEXT = "Loading sessions…"
    private const val PAST_FAILED_PREFIX = "Couldn't load sessions: "
    private const val NO_PAST_SESSIONS_TEXT = "No past sessions yet"
    private const val LOAD_MORE_LABEL = "Load more"
    private const val LOADING_MORE_LABEL = "Loading…"
    private const val LOAD_MORE_FAILED_PREFIX = "Couldn't load more: "

    /** A finalizing session's row tag and its detail's note. */
    private const val FINALIZING_TEXT = "Finalizing"

    private const val DETAIL_LOADING_TEXT = "Loading session…"
    private const val DETAIL_FAILED_PREFIX = "Couldn't load the session: "
    private const val BACK_LABEL = "Back"
    private const val DELETE_LABEL = "Delete"
    private const val CONFIRM_DELETE_LABEL = "Click again to delete"
    private const val DELETING_LABEL = "Deleting…"

    /** Before a picked row's place in the pick order: `#1`. */
    private const val PICK_ORDER_PREFIX = "#"

    /** [MenuPill.key]s of the tab's buttons. */
    private const val START_SESSION_KEY = "start-session"
    private const val STOP_KEY = "stop"
    private const val START_KEY = "start"
    private const val CANCEL_KEY = "cancel"
    private const val BACK_KEY = "back"
    private const val DELETE_KEY = "delete"

    /** The picker's search field's widest, in GUI pixels; narrower when the buttons need the room. */
    private const val SEARCH_FIELD_WIDTH = 160

    /** Between the running session's lines and the past sessions' heading. */
    private const val SECTION_GAP = MenuLayout.STRIP_GAP

    /**
     * One of the tab's buttons: drawn and clickable while [active], else muted and ignored; a
     * [confirm] one waits for its confirming click (error-colored text).
     */
    private data class TabButton(val pill: MenuPill, val active: Boolean, val confirm: Boolean = false)

    /**
     * What the tab's list shows: the running session's [lines], the picker's [options], or the
     * [past] sessions (below the [lines] while one runs).
     */
    private data class Content(val lines: List<String>, val options: List<DyeOption>, val past: PastList?)

    /**
     * The past sessions part of the list: [message] instead of rows (loading, a failure, none yet),
     * else a row per one of [sessions] and a Load more row when [loadMore].
     */
    private data class PastList(val message: HistoryTabView.Message?, val sessions: List<SessionSummary>, val loadMore: Boolean) {
        val rowCount: Int get() = if (message != null) 0 else sessions.size + if (loadMore) 1 else 0
    }

    /**
     * Where the past sessions sit in the list, from its unscrolled top: the [heading] line, then the
     * rows or message from [body] down to [end], the list's bottom.
     */
    private data class PastOffsets(val heading: Int, val body: Int, val end: Int)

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

    /** One line of a session's detail: [text] in [argb]; the [toggle] line opens or closes `Also gained`. */
    private data class DetailLine(val text: String, val argb: Int, val toggle: Boolean = false)

    /**
     * Where the detail's parts sit: Back and Delete right-aligned on the top [row], the [notes]
     * (Finalizing, a failed delete) a line each from [notesY], and the [viewport] of its lines
     * [contentHeight] tall below them.
     */
    private data class DetailLayout(
        val row: Rect,
        val buttons: List<TabButton>,
        val notes: List<HistoryTabView.Message>,
        val notesY: Int,
        val viewport: Rect,
        val contentHeight: Int,
    )

    /** The tab in [area], for [model]; hover-styles the button or row under ([mouseX], [mouseY]). */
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
        if (state != SessionsTabState.UNLINKED && model.detailId != null) {
            drawDetail(screen, context, font, model, area, mouseX, mouseY)
            return
        }
        val nowMs = System.currentTimeMillis()
        val content = content(model, state, session, nowMs)
        val layout = layout(font, model, state, area, content)
        model.scroll = MenuLayout.clampScroll(model.scroll, layout.contentHeight, layout.viewport.height)
        placeField(screen, model, layout.field)
        if (state == SessionsTabState.UNLINKED) {
            screen.drawMessage(context, SESSIONS_NOT_LINKED_TEXT, UiTheme.Colors.TEXT_SUBTLE, area)
            return
        }
        drawButtons(screen, context, layout.buttons, mouseX, mouseY)
        val textLeft = layout.field?.let { it.right + MenuLayout.STRIP_ITEM_GAP } ?: layout.row.x
        val textRight = (layout.buttons.minOfOrNull { it.pill.rect.x } ?: layout.row.right) - MenuLayout.STRIP_ITEM_GAP
        val rowText = when (state) {
            SessionsTabState.RUNNING -> session?.let { sessionsRunningHeader(it.detail, nowMs) to UiTheme.Colors.TEXT_PRIMARY }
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
            SessionsTabState.RUNNING, SessionsTabState.IDLE -> screen.drawScrolled(context, viewport, layout.contentHeight, model.scroll) {
                for ((index, line) in content.lines.withIndex()) {
                    val y = viewport.y + index * lineStride(font) - model.scroll
                    UiDraw.drawText(context, font, line, viewport.x, y, UiTheme.Colors.TEXT_SECONDARY)
                }
                content.past?.let { drawPast(context, font, model, it, content.lines.size, viewport, mouseX, mouseY) }
            }
            SessionsTabState.PICKING -> {
                val renderCtx = RenderContext(context, Util.getMillis(), false)
                screen.drawScrolled(context, viewport, layout.contentHeight, model.scroll) {
                    for ((index, option) in content.options.withIndex()) {
                        val rowY = MenuLayout.historyRowY(viewport.y, index) - model.scroll
                        if (rowY >= viewport.bottom) break // rows run downwards, so every later one is below too
                        if (rowY + MenuLayout.HISTORY_ROW_HEIGHT <= viewport.y) continue
                        drawPickRow(screen, context, renderCtx, font, option, model.picked, viewport.x, rowY, viewport.right)
                    }
                }
            }
            SessionsTabState.UNLINKED -> Unit
        }
    }

    /**
     * Runs the button or row at ([mouseX], [mouseY]) in [area]: Stop stops the running session,
     * Start session opens the picker, Cancel closes it, Start starts the session on the picks, and a
     * picker row toggles its dye; a past session's row opens its detail and Load more lists older
     * ones. While a start or stop runs its buttons and the picker rows take no clicks. In a detail,
     * Back returns to the list, Delete deletes on its second click (never on a [doubled] click's
     * second half), and `Also gained` opens or closes. Returns whether a button or row took the click.
     */
    fun click(font: Font, model: SessionsTabModel, area: Rect, mouseX: Double, mouseY: Double, doubled: Boolean): Boolean {
        val session = GrindSessions.currentSession
        val state = state(model, session)
        if (state == SessionsTabState.UNLINKED) return false
        if (model.detailId != null) return clickDetail(font, model, area, mouseX, mouseY, doubled)
        val content = content(model, state, session, System.currentTimeMillis())
        val layout = layout(font, model, state, area, content)
        val button = layout.buttons.firstOrNull { it.active && it.pill.rect.contains(mouseX, mouseY) }
        when (button?.pill?.key) {
            STOP_KEY -> model.stop()
            START_SESSION_KEY -> model.openPicker(font)
            CANCEL_KEY -> model.closePicker()
            START_KEY -> model.start()
            null -> {
                val past = content.past
                if (past != null) return clickPast(font, model, past, content.lines.size, layout.viewport, mouseX, mouseY)
                if (state != SessionsTabState.PICKING || model.starting) return false
                val index = MenuLayout.historyRowIndexAt(mouseX, mouseY, layout.viewport, content.options.size, model.scroll)
                    ?: return false
                model.toggle(content.options[index].dyeId)
            }
        }
        return true
    }

    /**
     * Scrolls the shown list (the running session's lines and the past sessions, the picker's rows,
     * or a detail's lines) by [vertical] notches. Returns whether a list shows.
     */
    fun scroll(font: Font, model: SessionsTabModel, area: Rect, vertical: Double): Boolean {
        val session = GrindSessions.currentSession
        val state = state(model, session)
        if (state == SessionsTabState.UNLINKED) return false // no list shows
        if (model.detailId != null) {
            val layout = detailLayout(font, model, area, detailLines(model).size, Util.getMillis())
            model.detailScroll = scrolled(model.detailScroll, vertical, layout.contentHeight, layout.viewport)
            return true
        }
        val layout = layout(font, model, state, area, content(model, state, session, System.currentTimeMillis()))
        model.scroll = scrolled(model.scroll, vertical, layout.contentHeight, layout.viewport)
        return true
    }

    /** [scroll] moved by [vertical] notches, kept within [contentHeight] shown in [viewport]. */
    private fun scrolled(scroll: Int, vertical: Double, contentHeight: Int, viewport: Rect): Int =
        MenuLayout.clampScroll(scroll - (vertical * MenuLayout.SCROLL_STEP).toInt(), contentHeight, viewport.height)

    /** [sessionsTabState] for the player's link, [session]'s detail and [model]'s picker. */
    private fun state(model: SessionsTabModel, session: CurrentSession?): SessionsTabState =
        sessionsTabState(ConfigManager.config.isLinked(), session?.detail, model.picking)

    /** The running [session]'s lines below the header: the HUD widget's, without its own header line. */
    private fun bodyLines(session: CurrentSession, nowMs: Long): List<String> =
        sessionHudLines(session.detail, nowMs, SessionHudFeature.live(session)).drop(1)

    /**
     * What the list shows for [state]: the running [session]'s lines at [nowMs] over the past
     * sessions, the past sessions alone, or the picker's dyes.
     */
    private fun content(model: SessionsTabModel, state: SessionsTabState, session: CurrentSession?, nowMs: Long): Content =
        when (state) {
            SessionsTabState.RUNNING -> Content(session?.let { bodyLines(it, nowMs) }.orEmpty(), emptyList(), pastList(model))
            SessionsTabState.IDLE -> Content(emptyList(), emptyList(), pastList(model))
            SessionsTabState.PICKING -> Content(emptyList(), DyeCatalog.filter(model.query, SESSION_FOCUS_DYES), null)
            SessionsTabState.UNLINKED -> Content(emptyList(), emptyList(), null)
        }

    /**
     * The past sessions part of the list for [model]: the History tab's loading or failure message
     * until the first page lands, `No past sessions yet` with none, else the sessions with Load more
     * while older ones are left.
     */
    private fun pastList(model: SessionsTabModel): PastList {
        val message = when (val current = model.pastState) {
            null, is FetchState.Loading -> HistoryTabView.Message(PAST_LOADING_TEXT, UiTheme.Colors.TEXT_SUBTLE)
            is FetchState.Failed -> HistoryTabView.Message("$PAST_FAILED_PREFIX${current.message}", UiTheme.Colors.STATUS_ERROR)
            is FetchState.Loaded -> null
        }
        if (message != null) return PastList(message, emptyList(), loadMore = false)
        val sessions = model.pastSessions
        val loadMore = model.nextBefore != null
        if (sessions.isEmpty() && !loadMore) {
            return PastList(HistoryTabView.Message(NO_PAST_SESSIONS_TEXT, UiTheme.Colors.TEXT_SUBTLE), emptyList(), loadMore = false)
        }
        return PastList(null, sessions, loadMore)
    }

    /** Where [past] sits below [lineCount] running lines (a [SECTION_GAP] between, none without lines). */
    private fun pastOffsets(font: Font, lineCount: Int, past: PastList): PastOffsets {
        val heading = if (lineCount > 0) lineCount * lineStride(font) + SECTION_GAP else 0
        val body = heading + lineStride(font)
        val end = if (past.message != null) body + font.lineHeight else MenuLayout.historyRowY(body, past.rowCount)
        return PastOffsets(heading, body, end)
    }

    /**
     * The tab's parts in [area] for [state]: its buttons right-aligned on the top row (Stop, Start
     * session, or Cancel then Start), the picker's search field at the row's left, the picker's error
     * line under the row, then the list of [content] to the bottom of [area].
     */
    private fun layout(font: Font, model: SessionsTabModel, state: SessionsTabState, area: Rect, content: Content): Layout {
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
        val past = content.past
        val contentHeight = when {
            past != null -> pastOffsets(font, content.lines.size, past).end
            state == SessionsTabState.PICKING -> MenuLayout.historyRowY(listTop, content.options.size) - listTop
            else -> 0
        }
        return Layout(row, placed, field, errorY, Rect(area.x, listTop, area.width, area.bottom - listTop), contentHeight)
    }

    /**
     * [past] below [lineCount] running lines in [viewport], scrolled by the [model]'s scroll: the
     * heading, then its message, or its rows (the one under ([mouseX], [mouseY]) hover-styled),
     * skipping rows outside the viewport.
     */
    private fun drawPast(
        context: GuiGraphicsExtractor,
        font: Font,
        model: SessionsTabModel,
        past: PastList,
        lineCount: Int,
        viewport: Rect,
        mouseX: Int,
        mouseY: Int,
    ) {
        val offsets = pastOffsets(font, lineCount, past)
        val top = viewport.y - model.scroll
        UiDraw.drawText(context, font, PAST_HEADING, viewport.x, top + offsets.heading, UiTheme.Colors.TEXT_PRIMARY)
        if (past.message != null) {
            val fitted = MenuCards.fitText(past.message.text, viewport.width) { font.width(it) }
            UiDraw.drawText(context, font, fitted, viewport.x, top + offsets.body, past.message.argb)
            return
        }
        val hovered = pastRowAt(font, past, lineCount, viewport, model.scroll, mouseX.toDouble(), mouseY.toDouble())
        val zone = ZoneId.systemDefault()
        for (index in 0 until past.rowCount) {
            val rowY = MenuLayout.historyRowY(top + offsets.body, index)
            if (rowY >= viewport.bottom) break // rows run downwards, so every later one is below too
            if (rowY + MenuLayout.HISTORY_ROW_HEIGHT <= viewport.y) continue
            val summary = past.sessions.getOrNull(index)
            if (summary != null) {
                drawSessionRow(context, font, summary, zone, viewport.x, rowY, viewport.right, hovered == index)
            } else {
                drawLoadMoreRow(context, font, model, viewport.x, rowY, viewport.right, hovered == index && !model.loadingMore)
            }
        }
    }

    /**
     * A past session's row or Load more ([past.sessions][PastList.sessions] then Load more) at
     * ([mouseX], [mouseY]) in [viewport], scrolled by [scroll]; null outside them.
     */
    private fun pastRowAt(
        font: Font,
        past: PastList,
        lineCount: Int,
        viewport: Rect,
        scroll: Int,
        mouseX: Double,
        mouseY: Double,
    ): Int? {
        // The rows start pastOffsets' body below the list's top: as if scrolled up that much less.
        val bodyOffset = pastOffsets(font, lineCount, past).body
        return MenuLayout.historyRowIndexAt(mouseX, mouseY, viewport, past.rowCount, scroll - bodyOffset)
    }

    /**
     * Runs the past session's row at ([mouseX], [mouseY]): opens its detail, or Load more lists the
     * page after (not while one loads). Returns whether a row took the click.
     */
    private fun clickPast(
        font: Font,
        model: SessionsTabModel,
        past: PastList,
        lineCount: Int,
        viewport: Rect,
        mouseX: Double,
        mouseY: Double,
    ): Boolean {
        val index = pastRowAt(font, past, lineCount, viewport, model.scroll, mouseX, mouseY) ?: return false
        val summary = past.sessions.getOrNull(index)
        when {
            summary != null -> model.openDetail(summary.id)
            model.loadingMore -> return false
            else -> model.loadMore()
        }
        return true
    }

    /**
     * One past session's row with its top at [y] between [left] and [right], on a card (its border
     * brighter when [hovered]): [sessionRowText] in [zone], fitted before a finalizing one's tag,
     * which is right-aligned.
     */
    private fun drawSessionRow(
        context: GuiGraphicsExtractor,
        font: Font,
        summary: SessionSummary,
        zone: ZoneId,
        left: Int,
        y: Int,
        right: Int,
        hovered: Boolean,
    ) {
        drawRowCard(context, left, y, right, hovered)
        val textY = y + (MenuLayout.ICON_BOX - font.lineHeight) / 2
        var textRight = right - MenuLayout.CARD_PADDING
        if (summary.status == SESSION_STATUS_FINALIZING) {
            textRight -= font.width(FINALIZING_TEXT)
            UiDraw.drawText(context, font, FINALIZING_TEXT, textRight, textY, UiTheme.Colors.ACCENT_SECONDARY)
            textRight -= MenuLayout.TEXT_GAP
        }
        val textX = left + MenuLayout.CARD_PADDING
        val text = MenuCards.fitText(sessionRowText(summary, zone), textRight - textX) { font.width(it) }
        UiDraw.drawText(context, font, text, textX, textY, UiTheme.Colors.TEXT_PRIMARY)
    }

    /**
     * The Load more row with its top at [y] between [left] and [right], on a card: `Load more`
     * centred (brighter when [hovered]), `Loading…` while it loads, or its last failure.
     */
    private fun drawLoadMoreRow(
        context: GuiGraphicsExtractor,
        font: Font,
        model: SessionsTabModel,
        left: Int,
        y: Int,
        right: Int,
        hovered: Boolean,
    ) {
        drawRowCard(context, left, y, right, hovered)
        val moreError = model.moreError
        val (label, argb) = when {
            model.loadingMore -> LOADING_MORE_LABEL to UiTheme.Colors.TEXT_MUTED
            moreError != null -> "$LOAD_MORE_FAILED_PREFIX$moreError" to UiTheme.Colors.STATUS_ERROR
            hovered -> LOAD_MORE_LABEL to UiTheme.Colors.TEXT_PRIMARY
            else -> LOAD_MORE_LABEL to UiTheme.Colors.TEXT_SUBTLE
        }
        val width = right - left - 2 * MenuLayout.CARD_PADDING
        val fitted = MenuCards.fitText(label, width) { font.width(it) }
        UiDraw.drawText(
            context,
            font,
            fitted,
            left + MenuLayout.CARD_PADDING,
            y + (MenuLayout.ICON_BOX - font.lineHeight) / 2,
            argb,
            availableWidth = width,
            alignment = HorizontalAlignment.CENTER,
        )
    }

    /** A past-sessions row's card, [MenuLayout.ICON_BOX] tall, its border brighter when [hovered]. */
    private fun drawRowCard(context: GuiGraphicsExtractor, left: Int, y: Int, right: Int, hovered: Boolean) {
        UiDraw.filledBox(
            context,
            left,
            y,
            right - left,
            MenuLayout.ICON_BOX,
            UiTheme.Colors.CARD_BACKGROUND,
            if (hovered) UiTheme.Colors.PILL_HOVER_BORDER else UiTheme.Colors.CARD_BORDER,
        )
    }

    /**
     * The shown session's detail in [area]: Back and Delete with its header before them once
     * loaded, the Finalizing note and a failed delete's error below, then its lines ([detailLines])
     * scrolling below, the `Also gained` toggle hover-styled under ([mouseX], [mouseY]); or the
     * History tab's loading or failure message in their place.
     */
    private fun drawDetail(
        screen: DyeTrackerMenuScreen,
        context: GuiGraphicsExtractor,
        font: Font,
        model: SessionsTabModel,
        area: Rect,
        mouseX: Int,
        mouseY: Int,
    ) {
        val detailState = model.detailState
        val detail = (detailState as? FetchState.Loaded)?.data
        val lines = detailLines(model)
        val layout = detailLayout(font, model, area, lines.size, Util.getMillis())
        model.detailScroll = MenuLayout.clampScroll(model.detailScroll, layout.contentHeight, layout.viewport.height)
        drawButtons(screen, context, layout.buttons, mouseX, mouseY)
        if (detail != null) {
            val textRight = (layout.buttons.minOfOrNull { it.pill.rect.x } ?: layout.row.right) - MenuLayout.STRIP_ITEM_GAP
            val header = MenuCards.fitText(sessionDetailHeader(detail, ZoneId.systemDefault()), textRight - layout.row.x) { font.width(it) }
            UiDraw.drawText(context, font, header, layout.row.x, centredTextY(layout.row, font), UiTheme.Colors.TEXT_PRIMARY)
        }
        for ((index, note) in layout.notes.withIndex()) {
            val fitted = MenuCards.fitText(note.text, layout.row.width) { font.width(it) }
            UiDraw.drawText(context, font, fitted, layout.row.x, layout.notesY + index * lineStride(font), note.argb)
        }
        val viewport = layout.viewport
        val message = when (detailState) {
            null, is FetchState.Loading -> HistoryTabView.Message(DETAIL_LOADING_TEXT, UiTheme.Colors.TEXT_SUBTLE)
            is FetchState.Failed -> HistoryTabView.Message("$DETAIL_FAILED_PREFIX${detailState.message}", UiTheme.Colors.STATUS_ERROR)
            is FetchState.Loaded -> null
        }
        if (message != null) {
            // A tiny screen leaves no list area; centring in it would put the message on the buttons.
            if (viewport.height > 0) screen.drawMessage(context, message.text, message.argb, viewport)
            return
        }
        val hovered = toggleAt(font, lines, viewport, model.detailScroll, mouseX.toDouble(), mouseY.toDouble())
        screen.drawScrolled(context, viewport, layout.contentHeight, model.detailScroll) {
            for ((index, line) in lines.withIndex()) {
                val y = viewport.y + index * lineStride(font) - model.detailScroll
                if (y >= viewport.bottom) break // lines run downwards, so every later one is below too
                val argb = if (index == hovered) UiTheme.Colors.TEXT_PRIMARY else line.argb
                val fitted = MenuCards.fitText(line.text, viewport.width) { font.width(it) }
                UiDraw.drawText(context, font, fitted, viewport.x, y, argb)
            }
        }
    }

    /**
     * Runs the detail's button or toggle at ([mouseX], [mouseY]) in [area]: Back, Delete (at
     * [Util.getMillis], [doubled] passed on) or `Also gained`. Returns whether one took the click.
     */
    private fun clickDetail(
        font: Font,
        model: SessionsTabModel,
        area: Rect,
        mouseX: Double,
        mouseY: Double,
        doubled: Boolean,
    ): Boolean {
        val nowMs = Util.getMillis()
        val lines = detailLines(model)
        val layout = detailLayout(font, model, area, lines.size, nowMs)
        val button = layout.buttons.firstOrNull { it.active && it.pill.rect.contains(mouseX, mouseY) }
        when (button?.pill?.key) {
            BACK_KEY -> model.closeDetail()
            DELETE_KEY -> model.clickDelete(nowMs, doubled)
            null -> {
                toggleAt(font, lines, layout.viewport, model.detailScroll, mouseX, mouseY) ?: return false
                model.toggleAlso()
            }
        }
        return true
    }

    /**
     * The shown session's lines once its detail is loaded, else none: its focus dyes ([detailSections]),
     * then with focus dyes the `Also gained (<n>)` toggle over the other dyes and the counters, shown
     * while [SessionsTabModel.alsoExpanded]; without focus dyes those, always shown.
     */
    private fun detailLines(model: SessionsTabModel): List<DetailLine> {
        val detail = (model.detailState as? FetchState.Loaded)?.data ?: return emptyList()
        val sections = detailSections(detail)
        val focus = sections.focus.map { DetailLine(it.text, UiTheme.Colors.TEXT_PRIMARY) }
        val rest = sections.also.map { DetailLine(it.text, UiTheme.Colors.TEXT_SECONDARY) } +
            sections.counters.map { DetailLine(it.text, UiTheme.Colors.TEXT_SUBTLE) }
        if (!sections.collapsible) return focus + rest
        val toggle = DetailLine(alsoGainedText(rest.size), UiTheme.Colors.ACCENT_SECONDARY, toggle = true)
        return focus + toggle + if (model.alsoExpanded) rest else emptyList()
    }

    /**
     * The detail's parts in [area] for [lineCount] lines: Back then Delete right-aligned on the top
     * row (Delete armed at [nowMs] reads `Click again to delete`, a delete running `Deleting…`),
     * the Finalizing note and a failed delete's error a line each below it, then the lines.
     */
    private fun detailLayout(font: Font, model: SessionsTabModel, area: Rect, lineCount: Int, nowMs: Long): DetailLayout {
        val row = Rect(area.x, area.y, area.width, MenuLayout.PILL_HEIGHT)
        val armed = !model.deleting && deleteConfirmPending(model.deleteArmedAtMs, nowMs)
        val deleteLabel = when {
            model.deleting -> DELETING_LABEL
            armed -> CONFIRM_DELETE_LABEL
            else -> DELETE_LABEL
        }
        val buttons = alignRight(
            listOf(
                button(font, BACK_KEY, BACK_LABEL, primary = false, active = true),
                button(font, DELETE_KEY, deleteLabel, primary = false, active = !model.deleting).copy(confirm = armed),
            ),
            row,
        )
        val finalizing = (model.detailState as? FetchState.Loaded)?.data?.status == SESSION_STATUS_FINALIZING
        val notes = listOfNotNull(
            HistoryTabView.Message(FINALIZING_TEXT, UiTheme.Colors.ACCENT_SECONDARY).takeIf { finalizing },
            model.deleteError?.let { HistoryTabView.Message(it, UiTheme.Colors.STATUS_ERROR) },
        )
        val notesY = row.bottom + MenuLayout.STRIP_GAP
        val listTop = notesY + notes.size * lineStride(font)
        return DetailLayout(
            row,
            buttons,
            notes,
            notesY,
            Rect(area.x, listTop, area.width, area.bottom - listTop),
            lineCount * lineStride(font),
        )
    }

    /**
     * The index of the `Also gained` toggle in [lines] when ([mouseX], [mouseY]) is on its text in
     * [viewport], scrolled by [scroll]; else null.
     */
    private fun toggleAt(font: Font, lines: List<DetailLine>, viewport: Rect, scroll: Int, mouseX: Double, mouseY: Double): Int? {
        val inViewport = mouseX >= viewport.x && mouseX < viewport.right && mouseY >= viewport.y && mouseY < viewport.bottom
        if (!inViewport) return null
        val index = floor((mouseY - (viewport.y - scroll)) / lineStride(font)).toInt()
        val line = lines.getOrNull(index)?.takeIf { it.toggle } ?: return null
        return index.takeIf { mouseX < viewport.x + font.width(line.text) }
    }

    /** [buttons], hover-styled under ([mouseX], [mouseY]): muted while inactive, error-colored while confirming. */
    private fun drawButtons(
        screen: DyeTrackerMenuScreen,
        context: GuiGraphicsExtractor,
        buttons: List<TabButton>,
        mouseX: Int,
        mouseY: Int,
    ) {
        for (button in buttons) {
            val style = when {
                !button.active -> DyeTrackerMenuScreen.PillStyle.INACTIVE
                button.confirm -> DyeTrackerMenuScreen.PillStyle.CONFIRM
                button.pill.selected -> DyeTrackerMenuScreen.PillStyle.SELECTED
                else -> DyeTrackerMenuScreen.PillStyle.UNSELECTED
            }
            val hovered = button.active && button.pill.rect.contains(mouseX.toDouble(), mouseY.toDouble())
            screen.drawPill(context, button.pill, hovered, style)
        }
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

    /** How far apart the running session's lines are: the session HUD widget's line gap apart. */
    private fun lineStride(font: Font): Int = font.lineHeight + SessionHudFeature.LINE_GAP_PX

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
