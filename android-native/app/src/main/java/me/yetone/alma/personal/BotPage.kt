// A bot's page: its face and its chat, what it is called and does, what it
// runs on, then the pages behind it (personality, routines, memory, chats).
// Everything saves by itself (AutoSave); what is seldom changed is under
// Advanced (iOS: BotPage.swift).

package me.yetone.alma.personal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.yetone.alma.agents.AdvancedSection
import me.yetone.alma.app.AppModel
import me.yetone.alma.design.*
import me.yetone.alma.networking.AlmaApi
import me.yetone.alma.support.AutoSave
import me.yetone.alma.support.ErrorText
import me.yetone.alma.support.JsonValue
import me.yetone.alma.support.L10n

/** The pages behind a bot's own, by their place in the path. */
internal object BotSubPage {
    private const val SOUL = "botsoul:"
    private const val USER = "botuser:"
    private const val ROUTINES = "botroutines:"
    private const val MEMORY = "botkept:"
    private const val CHATS = "botchats:"
    private val all = listOf(SOUL, USER, ROUTINES, MEMORY, CHATS)

    fun soul(bot: String) = SOUL + bot
    fun user(bot: String) = USER + bot
    fun routines(bot: String) = ROUTINES + bot
    fun memory(bot: String) = MEMORY + bot
    fun chats(bot: String) = CHATS + bot

    /** Whose page it is; null for a page that isn't one of these. */
    fun botOf(id: String): String? = all.firstOrNull { id.startsWith(it) }?.let { id.removePrefix(it) }

    @Composable
    fun View(app: AppModel, id: String, edit: BotEditing, onBack: () -> Unit) {
        when {
            id.startsWith(SOUL) -> BotTextPage(
                "Personality", edit.soul, "Define this bot's persona, role, strengths, and boundaries…", edit.unread, edit::load, onBack,
            )
            id.startsWith(USER) -> BotTextPage(
                "USER.md", edit.user, "Their name, how to address them… Empty: your own profile.", edit.unread, edit::load, onBack,
            )
            id.startsWith(ROUTINES) -> BotSectionPage("Routines", onBack) { push -> BotRoutinesSection(app, edit.bot, edit.channels, push) }
            id.startsWith(MEMORY) -> BotSectionPage("Memory", onBack) { push -> BotMemorySection(app, edit.bot, push) }
            id.startsWith(CHATS) -> BotChatsPage(app, edit, onBack)
        }
    }
}

/** One bot as it is being edited: its page and the ones behind it share it. */
@Stable
internal class BotEditing(private val app: AppModel, val bot: BotProfile) {
    val draft = BotDraft(bot).let { d ->
        AutoSave(d, saved = d, scope = app.scope, tidy = { now, was -> now.over(was) }, merge = { now, was, new -> now.rebased(was, new) })
    }
    val soul = AutoSave("", scope = app.scope)
    val user = AutoSave("", scope = app.scope)
    var groups by mutableStateOf<List<BotGroupMembership>>(emptyList())
    var channels by mutableStateOf(bot.channels)

    /** Why the bot's own files couldn't be read. */
    var unread by mutableStateOf<String?>(null); private set

    val title: String get() = draft.saved?.name ?: bot.name

    /** A choice is saved at once, what is typed when it rests. */
    fun change(f: (BotDraft) -> BotDraft) {
        val old = draft.now
        val new = f(old)
        if (new == old) return
        draft.now = new
        if (new != draft.saved) draft.touch(if (new.typedOver(old)) AutoSave.TYPING_MS else 0)
    }

    /** Saves go to the computer this page was opened on. */
    fun connect(api: AlmaApi?) {
        api ?: return
        draft.send = send@{ value, was ->
            val patch = value.patch(was)
            if (patch.isEmpty()) return@send value
            val made = api.updateBot(bot.id, JsonValue.Obj(patch))
            app.bots.put(made)
            app.bots.scheduleRefresh(api)
            BotDraft(made)
        }
        soul.send = { text, _ -> api.updateBotSoul(bot.id, text); null }
        user.send = { text, _ -> api.updateBotUser(bot.id, text); null }
    }

    suspend fun load() {
        val api = app.api ?: return
        val asked = draft.asking()
        try {
            val detail = api.botDetail(bot.id)
            draft.read(BotDraft(detail.bot), asked)
            detail.soul?.let { soul.read(it, asked) }
            detail.user?.let { user.read(it, asked) }
            groups = detail.groups
            channels = detail.bot.channels
            unread = if (detail.soul == null) "This file can't be read" else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            unread = ErrorText.of(e, "This file can't be read")
        }
    }

    fun flush() {
        draft.flush()
        soul.flush()
        user.flush()
    }

    /** The bot is gone: nothing of it is sent any more. */
    fun stop() {
        draft.stop()
        soul.stop()
        user.stop()
    }
}

/** What was opened in one directory: a page gone from it is let go. */
@Stable
internal class BotEdits(private val app: AppModel) {
    private val open = mutableMapOf<String, BotEditing>()
    fun of(bot: BotProfile): BotEditing = open.getOrPut(bot.id) { BotEditing(app, bot) }
    fun close(edit: BotEditing) {
        edit.flush()
        if (open[edit.bot.id] === edit) open.remove(edit.bot.id)
    }
}

// MARK: - The page

@Composable
internal fun BotPage(app: AppModel, edits: BotEdits, bot: BotProfile, onBack: () -> Unit, onOpenThread: (String) -> Unit) {
    val edit = remember(bot.id) { edits.of(bot) }
    val draft = edit.draft
    val now = draft.now
    val kept = app.bots.detail(bot.id)
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var lookOpen by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(edit, app.api) {
        edit.connect(app.api)
        launch { edit.load() }
        launch { kept.loadRoutines(app.api) }
        launch { kept.loadMemory(app.api) }
    }
    LaunchedEffect(draft.saved) { if (!typing) draft.settle() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { edit.flush() }
    DisposableEffect(edit) { onDispose { edits.close(edit) } }

    val focus: (Boolean) -> Unit = { on ->
        if (typing && !on) {
            draft.flush()
            draft.settle()
        }
        typing = on
    }

    fun openChat() {
        val api = app.api ?: return
        if (busy) return
        edit.flush()
        busy = true
        errorText = null
        scope.launch {
            try {
                val tid = api.openBotDM(bot.id)
                app.bots.scheduleRefresh(api)
                onOpenThread(tid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                errorText = ErrorText.of(e, "Couldn't open the chat.")
            } finally {
                busy = false
            }
        }
    }

    BotPageFrame(edit.title, onBack) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = SettingsGrid.sectionGap),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BotFaceButton(now.avatar, now.color, bot.slug, lookOpen, app.botMood(bot)) { lookOpen = !lookOpen }
            Row(
                Modifier.height(40.dp).alpha(if (now.enabled) 1f else 0.5f)
                    .pressable(enabled = now.enabled && !busy) { openChat() }
                    .clip(CircleShape).background(Theme.Palette.pillHover).padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Sym("bubble.left", 16.dp, Theme.Text.primary)
                T("Open 1:1 Chat", IosFont.subheadline.semibold, Theme.Text.primary, maxLines = 1)
            }
            errorText?.let { T(it, IosFont.footnote, Theme.Text.destructive) }
        }
        if (lookOpen) BotLookSection(now, bot.slug, edit::change)

        IosSection {
            BotField("Name") { BotInput("Name", now.name, { v -> edit.change { it.copy(name = v) } }, "Name", onFocus = focus) }
            BotField(botRoleLabel) {
                BotInput(botRoleLabel, now.description, { v -> edit.change { it.copy(description = v) } }, "What it is good at", singleLine = false, onFocus = focus)
            }
            BotModelRow(app, now.model) { v -> edit.change { it.copy(model = v) } }
        }
        draft.error?.let { BotErrorFoot(it) }

        IosSection {
            BotLinkRow("Personality") { nav?.push(BotSubPage.soul(bot.id)) }
            if (kept.routinesSupported) BotLinkRow("Routines", kept.routines.size) { nav?.push(BotSubPage.routines(bot.id)) }
            if (kept.memorySupported) BotLinkRow("Memory") { nav?.push(BotSubPage.memory(bot.id)) }
            BotLinkRow("Channels", edit.channels.size + edit.groups.size, separator = false) { nav?.push(BotSubPage.chats(bot.id)) }
        }

        AdvancedSection(advanced, { advanced = !advanced }) {
            val hasUser = edit.user.saved != null
            BotField("Handle", wide = true) {
                BotInput("Handle", now.slug, { v -> edit.change { it.copy(slug = v) } }, keyboard = plainKeys, onFocus = focus)
            }
            BotField("Daily budget", wide = true, separator = hasUser || !bot.isDefault) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (now.budget.isNotEmpty()) T("$", IosFont.body, Theme.Text.secondary, verbatim = true)
                    BotInput(
                        "Daily budget", now.budget, { v -> edit.change { it.copy(budget = v) } }, "No limit",
                        keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal), onFocus = focus,
                    )
                }
            }
            if (hasUser) BotLinkRow("Who it talks with (USER.md)", separator = !bot.isDefault) { nav?.push(BotSubPage.user(bot.id)) }
            if (!bot.isDefault) {
                IosRow(separator = false, contentPadding = PaddingValues(horizontal = SettingsGrid.cardPadX, vertical = SettingsGrid.controlRowPadY)) {
                    T("Enabled", IosFont.body, Theme.Text.primary, Modifier.weight(1f))
                    IosToggle(now.enabled, { on -> edit.change { it.copy(enabled = on) } })
                }
            }
        }

        if (!bot.isDefault) {
            IosSection {
                IosRow(onClick = { if (!busy) confirmDelete = true }, separator = false) {
                    T("Delete Bot", IosFont.body, Theme.Text.destructive)
                }
            }
        }
    }

    if (confirmDelete) {
        BotDeleteConfirmation(bot, onDelete = {
            val api = app.api ?: return@BotDeleteConfirmation
            busy = true
            errorText = null
            scope.launch {
                try {
                    api.deleteBot(bot.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    errorText = ErrorText.of(e, "Couldn't delete the bot.")
                    busy = false
                    return@launch
                }
                edit.stop()
                // Leave the page first: the refresh drops the bot, and the
                // router shows nothing in its place, which would cancel this
                // scope before onBack ran and strand an empty page.
                onBack()
                app.scope.launch { app.bots.refresh(api) }
            }
        }, onDismiss = { confirmDelete = false })
    }
}

/** For a handle: nothing is capitalized or corrected. */
internal val plainKeys = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false)

/** A page of the bots' directory: rows under a bar with a way back. */
@Composable
internal fun BotPageFrame(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Theme.Surface.grouped)) {
        Column(
            Modifier.fillMaxSize().glassSource().verticalScroll(rememberScrollState())
                .padding(top = 66.dp, bottom = 24.dp).iosBottomSafeArea(),
            content = content,
        )
        NavBar(
            title = { NavTitle(title, verbatim = true) },
            modifier = Modifier.consumeWindowInsets(WindowInsets.statusBars),
            scrollEdge = Theme.Surface.grouped,
            inSheet = true,
            leading = { NavCircleButton("chevron.left", "Back") { onBack() } },
        )
    }
}

@Composable
private fun BotSectionPage(title: String, onBack: () -> Unit, content: @Composable ((String) -> Unit) -> Unit) {
    val nav = LocalNav.current
    BotPageFrame(L10n.tr(title), onBack) { content { nav?.push(it) } }
}

@Composable
private fun BotLinkRow(title: String, count: Int = 0, separator: Boolean = true, onClick: () -> Unit) {
    IosRow(onClick = onClick, separator = separator) {
        T(title, IosFont.body, Theme.Text.primary, Modifier.weight(1f), maxLines = 1)
        if (count > 0) {
            Spacer(Modifier.width(SettingsGrid.valueGapX))
            T("$count", IosFont.body, Theme.Text.secondary, maxLines = 1, verbatim = true)
        }
        Spacer(Modifier.width(SettingsGrid.accessoryGapX))
        Disclosure()
    }
}

/** Why a save didn't go, close under the fields it is about. */
@Composable
internal fun BotErrorFoot(text: String) {
    T(
        text, IosFont.footnote, Theme.Text.destructive,
        Modifier.padding(horizontal = SettingsGrid.pagePadX + SettingsGrid.cardPadX)
            .offset(y = -(SettingsGrid.sectionGap - SettingsGrid.footerTop)),
    )
}

// MARK: - One of the bot's files

/** One of the bot's files, the whole page to write in. Saved by itself. */
@Composable
internal fun BotTextPage(
    title: String,
    text: AutoSave<String>,
    prompt: String?,
    /** Why it couldn't be read. */
    unread: String?,
    retry: suspend () -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var trying by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    val said = L10n.tr(title)
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { text.flush() }
    DisposableEffect(text) { onDispose { text.flush() } }

    Box(Modifier.fillMaxSize().background(Theme.Surface.background)) {
        if (text.saved != null) {
            Column(Modifier.fillMaxSize().iosBottomSafeArea()) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val page = maxHeight
                    Box(Modifier.fillMaxSize().glassSource().verticalScroll(rememberScrollState())) {
                        BasicTextField(
                            text.now,
                            { v ->
                                text.now = v
                                if (v != text.saved) text.touch()
                            },
                            // The whole page takes the tap, not only the lines written.
                            Modifier.fillMaxWidth().heightIn(min = page)
                                .semantics { contentDescription = said }
                                .onFocusChanged { typing = it.isFocused },
                            textStyle = IosFont.body.copy(color = Theme.Text.primary),
                            cursorBrush = SolidColor(Theme.accent),
                            decorationBox = { field ->
                                Box(Modifier.padding(start = 17.dp, end = 17.dp, top = 74.dp, bottom = 16.dp)) {
                                    if (prompt != null && text.now.isEmpty()) T(prompt, IosFont.body, Theme.Text.tertiary)
                                    field()
                                }
                            },
                        )
                    }
                }
                text.error?.let { T(it, IosFont.footnote, Theme.Text.destructive, Modifier.padding(horizontal = 17.dp, vertical = 8.dp)) }
            }
        } else if (unread != null) {
            // Never an empty page to write over a file that is there.
            Column(
                Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                T(unread, IosFont.subheadline, Theme.Text.secondary)
                NavTextButton("Try Again", enabled = !trying) {
                    trying = true
                    scope.launch {
                        try { retry() } finally { trying = false }
                    }
                }
            }
        } else {
            Spinner(modifier = Modifier.align(Alignment.Center))
        }
        NavBar(
            title = { NavTitle(title) },
            modifier = Modifier.consumeWindowInsets(WindowInsets.statusBars),
            scrollEdge = Theme.Surface.background,
            inSheet = true,
            leading = { NavCircleButton("chevron.left", "Back") { onBack() } },
            trailing = { if (typing) NavTextButton("Done", prominent = true) { focus.clearFocus() } },
        )
    }
}

// MARK: - Where else it is written to

/** Chats bound to the bot, and the group chats it is in. */
@Composable
private fun BotChatsPage(app: AppModel, edit: BotEditing, onBack: () -> Unit) {
    val bot = edit.bot
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var joining by remember { mutableStateOf(false) }
    var binding by remember { mutableStateOf(false) }

    fun run(act: suspend (AlmaApi) -> Unit) {
        val api = app.api ?: return
        if (busy) return
        busy = true
        errorText = null
        scope.launch {
            try {
                act(api)
                app.bots.refresh(api)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                errorText = ErrorText.of(e, "Couldn't save")
            } finally {
                busy = false
            }
        }
    }

    BotPageFrame(L10n.tr("Channels"), onBack) {
        errorText?.let {
            T(it, IosFont.footnote, Theme.Text.destructive, Modifier.padding(horizontal = SettingsGrid.pagePadX + SettingsGrid.cardPadX).padding(bottom = SettingsGrid.headerBottom))
        }
        IosSection(header = "Chats", footer = "Chats here continue this bot's conversation in Alma — one context everywhere.") {
            edit.channels.forEach { ch ->
                key(ch.id) {
                    ChatRow(ch.displayName, botPlatformLabel(ch.platform), "Unbind", !busy) {
                        run { api ->
                            api.unbindBotChannel(bot.id, ch.platform, ch.chatId)
                            edit.channels = edit.channels.filter { it.id != ch.id }
                        }
                    }
                }
            }
            AddRow("Bind a Chat") { binding = true }
        }
        IosSection(header = "Group chats", footer = "Join this bot to Alma Team channels or external Telegram, Discord, Feishu, or WeChat groups.") {
            edit.groups.forEach { g ->
                key(g.id) {
                    ChatRow(g.targetName, "${L10n.tr(botPlatformLabel(g.platform))} · ${L10n.tr(g.modeLabel)}", "Leave", !busy) {
                        run { api ->
                            api.leaveBotGroup(bot.id, g.id)
                            edit.groups = edit.groups.filter { it.id != g.id }
                        }
                    }
                }
            }
            AddRow("Join Group Chat") { joining = true }
        }
    }
    if (joining) JoinGroupSheet(app, bot, onJoined = { scope.launch { edit.load() } }) { joining = false }
    if (binding) BindChannelSheet(app, bot, edit.channels.map { it.id }.toSet(), onBound = { edit.channels = it.channels }) { binding = false }
}

@Composable
private fun ChatRow(name: String, detail: String, out: String, enabled: Boolean, act: () -> Unit) {
    IosRow {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(SettingsGrid.subtitleGapY)) {
            T(name, IosFont.body, Theme.Text.primary, maxLines = 1, verbatim = true)
            T(detail, IosFont.footnote, Theme.Text.secondary, maxLines = 1)
        }
        Spacer(Modifier.width(SettingsGrid.trailingMinX))
        Box(Modifier.pressable(enabled) { act() }.padding(vertical = 8.dp, horizontal = 4.dp)) {
            T(out, IosFont.subheadline, Theme.Text.secondary, maxLines = 1)
        }
    }
}

@Composable
private fun AddRow(title: String, onClick: () -> Unit) {
    IosRow(onClick = onClick, separator = false) {
        Sym("plus", 16.dp, Theme.accent)
        Spacer(Modifier.width(SettingsGrid.rowGapX))
        T(title, IosFont.body, Theme.accent)
    }
}
