// Bots that ask for a job. Once a day the computer looks at the chats and the
// agents' sessions of each project, works out which role is missing there and
// has a bot apply for it (POST /api/bot-recruiting/look asks for a look now).
// Hired, the bot is made and says hello in a chat of its own; not needed, it
// is never made and that position isn't applied for again (iOS:
// BotApplicants.swift).

package me.yetone.alma.personal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.yetone.alma.agents.UndoNote
import me.yetone.alma.app.AppModel
import me.yetone.alma.design.*
import me.yetone.alma.support.ErrorText
import me.yetone.alma.support.Haptics
import me.yetone.alma.support.JsonValue
import me.yetone.alma.support.L10n

/** What an applicant would take on: "design engineer of Magpie". */
data class BotApplication(
    /** The project's name; empty when it is for the user's work as a whole. */
    val project: String = "",
    val role: String = "",
    /** The position, in the user's language. */
    val title: String = "",
    val duties: List<String> = emptyList(),
) {
    companion object {
        fun from(j: JsonValue?): BotApplication? {
            if (j !is JsonValue.Obj) return null
            return BotApplication(
                j["project"]?.string.orEmpty().trim(),
                j["role"]?.string.orEmpty(),
                j["title"]?.string.orEmpty().trim(),
                j["duties"]?.array.orEmpty().mapNotNull { it.string?.trim()?.ifEmpty { null } },
            )
        }
    }
}

/** Where the computer's look for open positions stands. */
data class BotRecruiting(
    val enabled: Boolean = true,
    val looking: Boolean = false,
    /** How the last look ended: applied, none, quiet, no_model, failed. */
    val outcome: String = "",
) {
    /** What to say of a look the reader asked for; null when an applicant
     *  came, who says it for themselves. */
    val said: String?
        get() = when (outcome) {
            "none", "quiet" -> "No open positions right now"
            "no_model" -> "Pick a model first, so Alma can look at your projects"
            "failed" -> FAILED
            else -> null
        }

    companion object {
        const val FAILED = "Couldn't look at your projects. Try again later."

        fun from(j: JsonValue?): BotRecruiting? {
            if (j !is JsonValue.Obj) return null
            return BotRecruiting(j["enabled"]?.bool ?: true, j["looking"]?.bool ?: false, j["outcome"]?.string.orEmpty())
        }
    }
}

/** The position applied for; a bot proposed without one is known by name. */
val BotProposal.position: String get() = application?.title?.ifEmpty { null } ?: name

/** "Applying as Design engineer for Magpie". */
val BotProposal.applyingAs: String
    get() {
        val project = application?.project.orEmpty()
        if (project.isEmpty()) return L10n.tr("Applying as %@").replace("%@", position)
        return L10n.tr("Applying as %1\$@ for %2\$@").replace("%1\$@", position).replace("%2\$@", project)
    }

/** The same where the row already says whose it is: "Design engineer for Magpie". */
val BotProposal.forWhat: String
    get() {
        val project = application?.project.orEmpty()
        if (project.isEmpty()) return position
        return L10n.tr("{position} for {project}").replace("{position}", position).replace("{project}", project)
    }

/** What was changed on the sheet before hiring; nothing when nothing was. */
internal fun BotProposal.overrides(own: BotDraft): Map<String, JsonValue> = BotDraft(this).let { own.over(it).patch(it) }

// MARK: - The applicant's sheet

/**
 * Who it is, what it applies for and why, what it would do; then hire it or
 * not. Closed without an answer, it goes on waiting.
 */
@Composable
internal fun BotApplicantSheet(
    app: AppModel,
    proposal: BotProposal,
    /** Told of the new bot's chat as the sheet closes. */
    onHired: (String) -> Unit,
    onRefused: (UndoNote) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberSheetState()
    val scope = rememberCoroutineScope()
    var draft by remember(proposal.id) { mutableStateOf(BotDraft(proposal)) }
    var lookOpen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun close(then: () -> Unit = {}) {
        scope.launch { sheet.hide() }.invokeOnCompletion {
            onDismiss()
            then()
        }
    }
    // Answered on another device meanwhile.
    val waiting = app.bots.pendingProposals.any { it.id == proposal.id }
    LaunchedEffect(waiting) { if (!waiting && !busy) close() }

    fun hire() {
        val api = app.api ?: return
        if (busy) return
        Haptics.impact(Haptics.Impact.Light)
        busy = true
        error = null
        scope.launch {
            try {
                val chat = app.bots.hire(proposal, proposal.overrides(draft), api)
                close { chat?.let(onHired) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Haptics.notify(Haptics.Notify.Error)
                error = ErrorText.of(e, "Couldn't save")
                busy = false
            }
        }
    }

    IosSheet(onDismiss = onDismiss, state = sheet, background = Theme.Surface.grouped, grabber = false) {
        CompositionLocalProvider(LocalSectionFill provides Sys.tertiarySystemBackground) {
            val edge = Theme.Surface.grouped
            Box(Modifier.fillMaxSize().background(Theme.Surface.grouped)) {
                Column(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.weight(1f).fillMaxWidth()
                            // The rows fade into the answers: cut off square
                            // above them, a card looked broken.
                            .drawWithContent {
                                drawContent()
                                drawRect(Brush.verticalGradient(listOf(edge.copy(alpha = 0f), edge), size.height - 28.dp.toPx(), size.height))
                            }
                            .glassSource().verticalScroll(rememberScrollState())
                            .padding(top = 66.dp, bottom = 28.dp),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = SettingsGrid.sectionGap),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            BotFaceButton(draft.avatar, draft.color, proposal.slug, lookOpen) { lookOpen = !lookOpen }
                            T(
                                proposal.applyingAs, IosFont.title3.semibold, Theme.Text.primary,
                                Modifier.semantics { heading() }, align = TextAlign.Center, verbatim = true,
                            )
                        }
                        if (lookOpen) BotLookSection(draft, proposal.slug) { draft = it(draft) }
                        if (proposal.reason.isNotEmpty()) {
                            IosSection {
                                IosRow(separator = false) {
                                    SelectionContainer(Modifier.weight(1f)) {
                                        T(proposal.reason, IosFont.callout, Theme.Palette.foreground2, verbatim = true)
                                    }
                                }
                            }
                        }
                        val duties = proposal.application?.duties.orEmpty()
                        if (duties.isNotEmpty()) {
                            IosSection(header = "What it will do") {
                                IosRow(separator = false) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        duties.forEach { duty ->
                                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                // Level with the first line's middle (21 dp a line).
                                                Box(Modifier.padding(top = 8.5.dp).size(4.dp).clip(CircleShape).background(Theme.Text.tertiary))
                                                T(duty, IosFont.callout, Theme.Text.primary, Modifier.weight(1f), verbatim = true)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        IosSection {
                            BotField("Name") { BotInput("Name", draft.name, { draft = draft.copy(name = it) }, "Name") }
                            BotField(botRoleLabel) {
                                BotInput(botRoleLabel, draft.description, { draft = draft.copy(description = it) }, "What it is good at", singleLine = false)
                            }
                            BotModelRow(app, draft.model) { draft = draft.copy(model = it) }
                        }
                    }
                    Column(
                        Modifier.fillMaxWidth().background(Theme.Surface.grouped).iosBottomSafeArea()
                            .padding(horizontal = SettingsGrid.pagePadX).padding(top = 10.dp, bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        error?.let { T(it, IosFont.footnote, Theme.Text.destructive) }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            AnswerButton("Not needed", Theme.Palette.pillHover, Theme.Text.primary, !busy) {
                                Haptics.selection()
                                close { app.bots.refuse(proposal, app.api, onRefused) }
                            }
                            AnswerButton("Hire", Theme.accent, Theme.Palette.primaryForeground, !busy, busy) { hire() }
                        }
                    }
                }
                NavBar(
                    title = null,
                    modifier = Modifier.consumeWindowInsets(WindowInsets.statusBars),
                    scrollEdge = Theme.Surface.grouped,
                    inSheet = true,
                    leading = { NavCircleButton("xmark", "Close") { close() } },
                )
            }
        }
    }
}

@Composable
private fun RowScope.AnswerButton(title: String, fill: Color, ink: Color, enabled: Boolean, busy: Boolean = false, act: () -> Unit) {
    Box(
        Modifier.weight(1f).height(50.dp).pressable(enabled) { act() }.clip(CircleShape).background(fill),
        contentAlignment = Alignment.Center,
    ) {
        T(title, IosFont.body.semibold, ink, Modifier.alpha(if (busy) 0f else 1f), maxLines = 1)
        if (busy) Spinner(color = ink)
    }
}

// MARK: - In the Bots page

/** An applicant in the list of bots: its face, its name and what it is for. */
@Composable
internal fun BotApplicantRow(proposal: BotProposal, modifier: Modifier = Modifier, separator: Boolean = true, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    IosRow(modifier, onClick = onClick, onLongClick = onLongClick, separator = separator) {
        BotAvatarCircle(proposal.avatar, proposal.color, 36.dp, proposal.slug)
        Spacer(Modifier.width(SettingsGrid.rowGapX))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(SettingsGrid.subtitleGapY)) {
            T(proposal.name, IosFont.body, Theme.Text.primary, maxLines = 1, verbatim = true)
            T(proposal.forWhat, IosFont.footnote, Theme.Text.secondary, maxLines = 2, verbatim = true)
        }
        Spacer(Modifier.width(SettingsGrid.trailingMinX))
        Box(
            Modifier.height(30.dp).clip(CircleShape).background(Theme.Palette.pillHover).padding(horizontal = 14.dp).clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) { T("View", IosFont.subheadline.medium, Theme.Text.primary, maxLines = 1) }
    }
}

/** Whether bots may apply by themselves, and a look right now. */
@Composable
internal fun BotPositionsSection(app: AppModel) {
    val recruiting = app.bots.recruiting ?: return
    val scope = rememberCoroutineScope()
    // A look was asked for here: its end is told here too.
    var asked by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(recruiting.looking) {
        if (!recruiting.looking && asked) {
            asked = false
            said = app.bots.recruiting?.said
        }
    }
    IosSection(
        header = "Open positions",
        footer = said ?: "Once a day Alma looks at what your projects need, and a bot asks to take it on",
    ) {
        IosRow(contentPadding = PaddingValues(horizontal = SettingsGrid.cardPadX, vertical = SettingsGrid.controlRowPadY)) {
            T("Let bots apply", IosFont.body, Theme.Text.primary, Modifier.weight(1f))
            Spacer(Modifier.width(SettingsGrid.trailingGapX))
            IosToggle(recruiting.enabled, { on ->
                Haptics.selection()
                app.setBotApplications(on)
            }, enabled = app.api != null)
        }
        IosRow(
            onClick = if (recruiting.looking) null else ({
                val api = app.api
                if (api != null) {
                    Haptics.selection()
                    asked = true
                    said = null
                    scope.launch {
                        try {
                            val status = api.lookForPositions()
                            // Over before it began: nothing new to read, or no model.
                            if (status != null && !status.looking) {
                                asked = false
                                said = status.said
                            }
                            app.bots.noteLook(status)
                            app.bots.scheduleRefresh(api)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            asked = false
                            said = BotRecruiting.FAILED
                        }
                    }
                }
            }),
            separator = false,
        ) {
            T(
                if (recruiting.looking) "Looking…" else "Look for open positions", IosFont.body,
                if (recruiting.looking) Theme.Text.secondary else Theme.Text.primary, Modifier.weight(1f),
            )
            if (recruiting.looking) Spinner()
        }
    }
}
