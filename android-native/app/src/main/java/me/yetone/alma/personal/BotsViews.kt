// Native Jetpack Compose views for Multi-Bot Personal Agents, Collaborative Bot Rooms,
// Goal Blackboards, and Group Chat Bot Memberships.
// Port of ios-native/Alma/Personal/BotsViews.swift.

package me.yetone.alma.personal

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import kotlinx.coroutines.launch
import me.yetone.alma.agents.ElapsedText
import me.yetone.alma.agents.UndoNote
import me.yetone.alma.app.AppModel
import me.yetone.alma.design.*
import me.yetone.alma.design.Ambient
import me.yetone.alma.design.ambientSwing
import me.yetone.alma.design.rememberAmbient
import me.yetone.alma.design.rememberSheetState
import me.yetone.alma.networking.AlmaApi
import me.yetone.alma.support.Haptics
import me.yetone.alma.support.JsonValue
import me.yetone.alma.support.L10n
import me.yetone.alma.threads.BotsOrderView
import me.yetone.alma.threads.NoteToast
import me.yetone.alma.threads.canOrderBots

// MARK: - Helpers

internal fun botPlatformLabel(platform: String): String = when (platform) {
    "telegram" -> "Telegram"
    "discord" -> "Discord"
    "feishu" -> L10n.tr("Feishu")
    "lark" -> "Lark"
    "weixin" -> L10n.tr("WeChat")
    "team" -> L10n.tr("Team")
    else -> platform
}

private fun botTargetKindLabel(kind: String): String = when (kind) {
    "team_channel" -> L10n.tr("Team Channel")
    "external_group" -> L10n.tr("External Group")
    else -> kind
}

private fun botRoleLabel(role: String): String = when (role) {
    "lead" -> L10n.tr("Lead")
    "reviewer" -> L10n.tr("Reviewer")
    "member" -> L10n.tr("Member")
    else -> role
}

private fun botGoalStatusLabel(status: String): String = when (status) {
    "planning" -> L10n.tr("Planning")
    "awaiting_plan_ok" -> L10n.tr("Awaiting approval")
    "executing" -> L10n.tr("Executing")
    "review" -> L10n.tr("In review")
    "done" -> L10n.tr("Done")
    "cancelled" -> L10n.tr("Cancelled")
    else -> status.replace('_', ' ')
}

private fun botTaskStatusLabel(status: String): String = when (status) {
    "todo" -> L10n.tr("To do")
    "running" -> L10n.tr("Running")
    "waiting_approval" -> L10n.tr("Waiting approval")
    "review" -> L10n.tr("In review")
    "done" -> L10n.tr("Done")
    "failed" -> L10n.tr("Failed")
    "blocked" -> L10n.tr("Blocked")
    else -> status.replace('_', ' ')
}

@Composable
private fun PillButton(
    label: String,
    symbol: String? = null,
    tint: Color = Theme.accent,
    filled: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val bg = when {
        !enabled -> Sys.tertiaryFill
        filled -> tint
        else -> tint.copy(alpha = 0.14f)
    }
    val fg = when {
        !enabled -> Sys.tertiaryLabel
        filled -> Color.White
        else -> tint
    }
    Row(
        Modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(remember { MutableInteractionSource() }, null, enabled) {
                Haptics.selection()
                onClick()
            }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (symbol != null) Sym(symbol, 11.dp, fg)
        T(label, IosFont.caption.copy(fontWeight = FontWeight.SemiBold), fg, maxLines = 1)
    }
}

@Composable
internal fun FormInputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    singleLine: Boolean = true,
    minHeight: Dp = 40.dp,
    monospace: Boolean = false,
    separator: Boolean = true,
) {
    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (label.isNotEmpty()) T(label, IosFont.caption.copy(fontWeight = FontWeight.Medium), Sys.secondaryLabel, maxLines = 1)
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = minHeight)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Sys.tertiaryFill)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
            ) {
                if (value.isEmpty() && placeholder.isNotEmpty()) {
                    T(
                        placeholder,
                        if (monospace) IosFont.footnote.copy(fontFamily = FontFamily.Monospace) else IosFont.body,
                        Sys.tertiaryLabel,
                        maxLines = if (singleLine) 1 else 3,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = singleLine,
                    textStyle = (if (monospace) IosFont.footnote.copy(fontFamily = FontFamily.Monospace) else IosFont.body)
                        .copy(color = Theme.Text.primary),
                    cursorBrush = SolidColor(Theme.accent),
                )
            }
        }
        if (separator) ListSeparator(Modifier.padding(horizontal = 16.dp))
    }
}

// MARK: - Chat Message Author Header & Speaking Pill

@Composable
fun BotAuthorHeader(author: BotAuthorMeta, modifier: Modifier = Modifier, mood: BotMood = BotMood.IDLE) {
    val seed = author.slug.ifEmpty { author.name }
    val tint = botReadableTint(author.color)
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BotAvatarCircle(avatar = author.avatar, colorHex = author.color, size = 20.dp, seed = seed, mood = mood)
        T(author.name, IosFont.footnote.copy(fontWeight = FontWeight.SemiBold), tint, maxLines = 1, verbatim = true)
        T(author.ran ?: "@${author.slug}", IosFont.caption2, Theme.Text.tertiary, maxLines = 1)
    }
}

/// The one status line for a running bot turn, above the composer in a bot
/// room and in a bot DM alike: who is thinking and for how long. A room's
/// members think at once, so it names them the way a group chat says who is
/// typing — "A is thinking", "A and B are thinking", "A and 3 more are
/// thinking" — with up to three faces stacked. Never more than one capsule
/// on screen.
@Composable
fun BotSpeakingCapsule(
    speakers: List<BotAuthorMeta>,
    startedAt: Instant?,
    modifier: Modifier = Modifier,
    /** The one speaker's conversation is being compacted first. */
    compacting: Boolean = false,
) {
    val lead = speakers.firstOrNull() ?: return
    val tint = botReadableTint(lead.color)
    val label = when (speakers.size) {
        1 -> if (compacting) "${lead.name} is compacting the conversation" else "${lead.name} is thinking"
        2 -> "${lead.name} and ${speakers[1].name} are thinking"
        else -> "${lead.name} and ${speakers.size - 1} more are thinking"
    }
    Row(
        modifier
            .clip(CircleShape)
            .background(Theme.Surface.card)
            .border(0.75.dp, tint.copy(alpha = 0.35f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val faces = speakers.take(3)
        if (faces.size == 1) {
            BotAvatarCircle(
                avatar = lead.avatar,
                colorHex = lead.color,
                size = 18.dp,
                seed = lead.slug.ifEmpty { lead.name },
                speaking = true,
            )
        } else {
            // Each face overlaps the one before by a third, ringed in the
            // capsule's fill so the edges stay apart; the first on top.
            Box(Modifier.size(width = (18 + 12 * (faces.size - 1) + 3).dp, height = 21.dp)) {
                faces.asReversed().forEachIndexed { r, who ->
                    val i = faces.size - 1 - r
                    Box(
                        Modifier
                            .offset(x = (12 * i).dp)
                            .size(21.dp)
                            .clip(CircleShape)
                            .background(Theme.Surface.card),
                        contentAlignment = Alignment.Center,
                    ) {
                        BotAvatarCircle(
                            avatar = who.avatar,
                            colorHex = who.color,
                            size = 18.dp,
                            seed = who.slug.ifEmpty { who.name },
                            speaking = true,
                        )
                    }
                }
            }
        }
        T(label, IosFont.caption.copy(fontWeight = FontWeight.Medium), Theme.Text.primary, maxLines = 1)
        startedAt?.let { ElapsedText(it, IosFont.caption, Theme.Text.secondary) }
        Spinner(SpinnerSize.mini, tint)
    }
}

/** The little pulse on a room member's avatar while that bot is speaking:
 *  the room chip's whole share of a running bot-room turn. */
@Composable
internal fun BotSpeakingDot(tint: Color) {
    val at = rememberAmbient(Ambient.Fade)
    Box(Modifier.size(9.dp).clip(CircleShape).background(Theme.Surface.card), contentAlignment = Alignment.Center) {
        Box(Modifier.size(6.dp).drawBehind { drawCircle(tint.copy(alpha = 0.35f + 0.65f * FastOutSlowInEasing.transform(ambientSwing(at.longValue, 600)))) })
    }
}

// MARK: - Collaborative Bot Room Banner & Goal Blackboard (in ChatView)

/** One task of a room's goal: how it stands, who has it, and Done. */
@Composable
private fun GoalTaskRow(app: AppModel, task: BotGoalTask, busy: Boolean, onDone: () -> Unit) {
    val owner = app.bots.bot(task.ownerBotId)
    val icon = when (task.status) {
        "done" -> "checkmark.circle.fill"
        "failed" -> "xmark.circle.fill"
        "blocked", "waiting_approval" -> "exclamationmark.circle.fill"
        "running" -> "arrow.clockwise"
        else -> "circle"
    }
    val iconColor = when (task.status) {
        "done" -> Theme.Status.done
        "failed", "blocked" -> Theme.Text.destructive
        "waiting_approval", "review" -> Theme.Status.waiting
        "running" -> Theme.accent
        else -> Theme.Text.tertiary
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Sym(icon, 14.dp, iconColor)
        Column(Modifier.weight(1f)) {
            T(task.title, IosFont.caption.copy(fontWeight = FontWeight.Medium), Theme.Text.primary, maxLines = 2, verbatim = true)
            T(
                "@${owner?.slug ?: task.ownerBotId} · ${botTaskStatusLabel(task.status)}${task.resultSummary?.let { " · $it" } ?: ""}",
                IosFont.caption2,
                Theme.Text.secondary,
                maxLines = 1,
            )
        }
        if (task.status != "done") {
            PillButton("Done", tint = Sys.green, enabled = !busy, onClick = onDone)
        }
    }
}

/**
 * How far a goal's tasks may grow before they scroll: two fifths of what the
 * keyboard leaves of the window. Without a limit a goal of a hundred tasks ran
 * off the foot of the screen, the buttons under it with it (#627).
 */
@Composable
private fun Modifier.goalTasksRoom(): Modifier {
    val window = LocalWindowInfo.current.containerSize
    val ime = WindowInsets.ime
    return layout { measurable, constraints ->
        val room = ((window.height - ime.getBottom(this)) * 0.4f).toInt().coerceAtLeast(96.dp.roundToPx())
        val list = measurable.measure(constraints.copy(minHeight = 0, maxHeight = minOf(room, constraints.maxHeight)))
        layout(list.width, list.height) { list.place(0, 0) }
    }
}

@Composable
fun BotRoomBannerView(app: AppModel, room: BotRoom, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var expandedGoal by remember { mutableStateOf(false) }
    var showMembers by remember { mutableStateOf(false) }
    var showGoalEditor by remember { mutableStateOf(false) }
    var showTaskEditor by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    // Who is speaking: the chip carries a pulsing dot, and the capsule above
    // the composer carries the turn's name and timer.
    // Every member thinking now: they think at once, and each chip pulses.
    val thinkingIds = app.bots.thinkingBots(room.threadId).map { it.botId }.toSet()

    fun runAction(block: suspend () -> Unit) {
        val api = app.api ?: return
        busy = true
        errorText = null
        scope.launch {
            try {
                block()
                app.bots.refresh(api)
            } catch (e: Throwable) {
                errorText = e.message ?: "Request failed"
            } finally {
                busy = false
            }
        }
    }

    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Theme.Spacing.gutter, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Theme.Surface.card.copy(alpha = 0.96f))
            .border(0.5.dp, Theme.Palette.border, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                room.members.forEach { m ->
                    val isSpeaking = m.botId in thinkingIds
                    val tint = botReadableTint(m.color)
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(Theme.Text.primary.copy(alpha = if (isSpeaking) 0.08f else 0.05f))
                            .border(
                                if (isSpeaking) 1.dp else 0.5.dp,
                                if (isSpeaking) tint.copy(alpha = 0.55f) else Theme.Palette.border,
                                CircleShape,
                            )
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.wrapContentSize(Alignment.BottomEnd, unbounded = true)) {
                            BotAvatarCircle(avatar = m.avatar, colorHex = m.color, size = 16.dp, seed = m.slug, mood = botMemberMood(room, isSpeaking))
                            if (isSpeaking) {
                                Box(Modifier.align(Alignment.BottomEnd).offset(x = 2.5.dp, y = 2.5.dp)) {
                                    BotSpeakingDot(tint)
                                }
                            }
                        }
                        T("@${m.slug}", IosFont.caption2.copy(fontWeight = if (isSpeaking) FontWeight.SemiBold else FontWeight.Medium), if (isSpeaking) tint else Theme.Text.primary, maxLines = 1)
                        // A group chat has no roles; old lead rooms keep theirs.
                        if (room.mode != "group" && m.role == "lead") {
                            T("Lead", sysFont(9, FontWeight.SemiBold), tint, maxLines = 1)
                        } else if (room.mode != "group" && m.role == "reviewer") {
                            T("Rev", sysFont(9, FontWeight.SemiBold), Sys.secondaryLabel, maxLines = 1)
                        }
                    }
                }
            }

            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(if (room.paused) Theme.accent.copy(alpha = 0.14f) else Sys.tertiaryFill)
                    .clickable(enabled = !busy) {
                        Haptics.selection()
                        runAction {
                            if (room.paused) app.api?.resumeRoom(room.threadId)
                            else app.api?.pauseRoom(room.threadId)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Sym(if (room.paused) "arrow.right" else "pause.fill", 12.dp, if (room.paused) Theme.accent else Theme.Text.primary)
            }

            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Sys.tertiaryFill)
                    .clickable(enabled = !busy) {
                        Haptics.selection()
                        showMembers = true
                    }
                    .semantics { contentDescription = L10n.tr("Manage room members") },
                contentAlignment = Alignment.Center,
            ) {
                Sym("person.2", 13.dp, Theme.Text.primary)
            }
        }

        // Budget / pause reason + Goal toggle row. A room is a group chat:
        // the bots decide among themselves who speaks, so no turn count.
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .clickable {
                        Haptics.selection()
                        expandedGoal = !expandedGoal
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val goal = room.activeGoal
                Sym("flag", 12.dp, if (goal != null) Theme.accent else Theme.Text.tertiary)
                if (goal != null) {
                    val done = goal.tasks.count { it.status == "done" }
                    T(
                        "${goal.title} · ${botGoalStatusLabel(goal.status)}${if (goal.tasks.isNotEmpty()) " ($done/${goal.tasks.size})" else ""}",
                        IosFont.caption.copy(fontWeight = FontWeight.Medium),
                        Theme.Text.primary,
                        maxLines = 1,
                    )
                } else {
                    T("Goal Board · Set a shared objective", IosFont.caption, Theme.Text.secondary, maxLines = 1)
                }
                Sym(if (expandedGoal) "chevron.up" else "chevron.down", 11.dp, Theme.Text.tertiary)
            }

            val metaParts = buildList {
                if (room.paused) add(L10n.tr("Paused"))
                if (room.budgetUsd != null) {
                    add("${PersonalMoney.format(room.spentUsd)}/${PersonalMoney.format(room.budgetUsd)}")
                }
            }
            T(
                metaParts.joinToString(" · "),
                IosFont.caption2,
                if (room.paused) Theme.Status.waiting else Theme.Text.tertiary,
                maxLines = 1,
            )
        }

        errorText?.let { err ->
            T(err, IosFont.caption2, Theme.Text.destructive)
        }

        AnimatedVisibility(expandedGoal) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Theme.Surface.background.copy(alpha = 0.7f))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val goal = room.activeGoal
                if (goal == null) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        T("No active goal yet.", IosFont.caption, Theme.Text.secondary)
                        PillButton("Set Goal", filled = true, enabled = !busy) { showGoalEditor = true }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            T(goal.title, IosFont.subheadline.copy(fontWeight = FontWeight.SemiBold), Theme.Text.primary, verbatim = true)
                            if (goal.objective.isNotEmpty()) {
                                T(goal.objective, IosFont.caption, Theme.Text.secondary, maxLines = 4)
                            }
                        }
                        PillButton("Edit", tint = Theme.Text.secondary, enabled = !busy) { showGoalEditor = true }
                    }

                    if (goal.decisions.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            T("Decisions", IosFont.caption2.copy(fontWeight = FontWeight.SemiBold), Theme.Text.tertiary)
                            goal.decisions.takeLast(3).forEach { d ->
                                T("• ${d.text}", IosFont.caption2, Theme.Text.secondary, maxLines = 2)
                            }
                        }
                    }

                    if (goal.tasks.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            T("Tasks (${goal.tasks.count { it.status == "done" }}/${goal.tasks.size})", IosFont.caption2.copy(fontWeight = FontWeight.SemiBold), Theme.Text.tertiary)
                            LazyColumn(
                                Modifier.fillMaxWidth().goalTasksRoom(),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                items(goal.tasks) { task ->
                                    GoalTaskRow(app, task, busy) {
                                        runAction { app.api?.updateRoomGoalTask(room.threadId, task.id, JsonValue.of("status" to "done")) }
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PillButton("+ Task", enabled = !busy) { showTaskEditor = true }
                        if (goal.status == "planning" || goal.status == "awaiting_plan_ok") {
                            PillButton("Start Goal", filled = true, enabled = !busy) {
                                runAction { app.api?.startRoomGoal(room.threadId) }
                            }
                        } else if (goal.status != "done" && goal.status != "cancelled") {
                            PillButton("Mark Done", tint = Sys.green, enabled = !busy) {
                                runAction { app.api?.updateRoomGoalStatus(room.threadId, "done") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMembers) {
        RoomMembersSheet(app, room) { showMembers = false }
    }
    if (showGoalEditor) {
        RoomGoalEditorSheet(app, room) { showGoalEditor = false }
    }
    if (showTaskEditor) {
        RoomTaskEditorSheet(app, room) { showTaskEditor = false }
    }
}

@Composable
private fun RoomMembersSheet(app: AppModel, room: BotRoom, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var role by remember { mutableStateOf("member") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val memberIds = remember(room.members) { room.members.map { it.botId }.toSet() }
    val available = app.bots.bots.filter { it.enabled && it.id !in memberIds }
    var creating by remember { mutableStateOf(false) }
    val roomModel = remember(room.threadId) { app.threadModel(room.threadId) }.thread?.model

    fun add(botId: String) {
        if (busy) return
        val api = app.api ?: return
        busy = true
        error = null
        scope.launch {
            try {
                api.addRoomMember(room.threadId, botId, role)
                app.bots.refresh(api)
            } catch (e: Throwable) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }

    fun caption(m: BotRoomMember): String {
        val key = BotRoomModels.key(
            bot = app.bots.bots.firstOrNull { it.id == m.botId }?.model,
            room = roomModel,
            fallback = app.settings.defaultModel,
        )
        return BotRoomModels.caption(
            slug = m.slug,
            role = if (room.mode == "group") null else botRoleLabel(m.role),
            model = BotRoomModels.runs(m.name, key, app.models),
        )
    }

    // What a bot not in the room yet would run on here.
    fun caption(b: BotProfile): String {
        val key = BotRoomModels.key(b.model, roomModel, app.settings.defaultModel)
        return BotRoomModels.caption(b.slug, null, BotRoomModels.runs(b.name, key, app.models))
    }

    IosSheet(onDismiss, rememberSheetState(skipPartiallyExpanded = false), twoDetents = true, background = Theme.Surface.grouped) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(top = 55.dp, bottom = 24.dp).iosBottomSafeArea(),
            ) {
                error?.let {
                    T(it, IosFont.footnote, Theme.Text.destructive, Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
                }
                IosSection(header = "Current Members") {
                    room.members.forEachIndexed { idx, m ->
                        IosRow(separator = idx < room.members.lastIndex) {
                            BotAvatarCircle(avatar = m.avatar, colorHex = m.color, size = 28.dp, seed = m.slug)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                T(m.name, IosFont.body, Theme.Text.primary, maxLines = 1, verbatim = true)
                                T(caption(m), IosFont.caption, Sys.secondaryLabel, maxLines = 1)
                            }
                            if (room.members.size > 1) {
                                PillButton("Remove", tint = Sys.red, enabled = !busy) {
                                    val api = app.api ?: return@PillButton
                                    busy = true
                                    error = null
                                    scope.launch {
                                        try {
                                            api.removeRoomMember(room.threadId, m.botId)
                                            app.bots.refresh(api)
                                        } catch (e: Throwable) {
                                            error = e.message
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                IosSection(header = "Add Bot to Room") {
                    if (room.mode != "group") {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                            SegmentedPicker(
                                listOf("member", "lead", "reviewer"),
                                role,
                                { when (it) { "lead" -> "Lead"; "reviewer" -> "Reviewer"; else -> "Member" } },
                                { role = it },
                            )
                        }
                        ListSeparator(Modifier.padding(horizontal = 16.dp))
                    }
                    available.forEach { b ->
                        IosRow(onClick = { add(b.id) }) {
                            BotAvatarCircle(avatar = b.avatar, colorHex = b.color, size = 28.dp, seed = b.slug)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                T(b.name, IosFont.body, Theme.Text.primary, maxLines = 1, verbatim = true)
                                T(caption(b), IosFont.caption, Sys.secondaryLabel, maxLines = 1)
                            }
                            Sym("plus", 15.dp, Theme.accent)
                        }
                    }
                    // A bot that does not exist yet is made here and joins,
                    // rather than on the Bots page first (X: @Tom75921632).
                    IosRow(separator = false, onClick = { if (!busy) creating = true }) {
                        T("Create Bot", IosFont.body, if (busy) Sys.tertiaryLabel else Theme.accent)
                    }
                }
            }
            NavBar(
                title = { NavTitle("Room Members") },
                trailing = { NavTextButton("Done") { onDismiss() } },
            )
        }
    }
    if (creating) {
        val sheet = rememberSheetState()
        fun close() {
            scope.launch { sheet.hide() }.invokeOnCompletion { creating = false }
        }
        IosSheet(onDismiss = { creating = false }, state = sheet, background = Theme.Surface.grouped, grabber = false) {
            CreateBotPage(app, onBack = ::close, onCreated = { add(it.id) }, closes = true)
        }
    }
}

@Composable
private fun RoomGoalEditorSheet(app: AppModel, room: BotRoom, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(room.activeGoal?.title ?: "") }
    var objective by remember { mutableStateOf(room.activeGoal?.objective ?: "") }
    var criteriaText by remember { mutableStateOf(room.activeGoal?.acceptanceCriteria?.joinToString("\n") ?: "") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    IosSheet(onDismiss, rememberSheetState(skipPartiallyExpanded = false), twoDetents = true, background = Theme.Surface.grouped) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(top = 55.dp, bottom = 24.dp).iosBottomSafeArea(),
            ) {
                error?.let {
                    T(it, IosFont.footnote, Theme.Text.destructive, Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
                }
                IosSection(header = "Shared Goal") {
                    FormInputField("Title", title, { title = it }, placeholder = "e.g. Ship v2 landing page")
                    FormInputField("Objective", objective, { objective = it }, placeholder = "What the bots should achieve together", singleLine = false, minHeight = 72.dp)
                    FormInputField("Acceptance Criteria (one per line)", criteriaText, { criteriaText = it }, placeholder = "Criterion 1\nCriterion 2", singleLine = false, minHeight = 84.dp, separator = false)
                }
            }
            NavBar(
                title = { NavTitle(if (room.activeGoal == null) "Set Goal" else "Edit Goal") },
                leading = { NavTextButton("Cancel") { onDismiss() } },
                trailing = {
                    NavTextButton("Save", prominent = true, enabled = !busy && title.trim().isNotEmpty()) {
                        val api = app.api ?: return@NavTextButton
                        busy = true
                        error = null
                        val criteria = criteriaText.lines().map { it.trim() }.filter { it.isNotEmpty() }
                        scope.launch {
                            try {
                                api.setRoomGoal(
                                    room.threadId,
                                    JsonValue.of(
                                        "title" to title.trim(),
                                        "objective" to objective.trim(),
                                        "acceptanceCriteria" to criteria,
                                    ),
                                )
                                app.bots.refresh(api)
                                onDismiss()
                            } catch (e: Throwable) {
                                error = e.message
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun RoomTaskEditorSheet(app: AppModel, room: BotRoom, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var ownerBotId by remember { mutableStateOf(room.members.firstOrNull()?.botId ?: "alma") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    IosSheet(onDismiss, rememberSheetState(skipPartiallyExpanded = false), twoDetents = true, background = Theme.Surface.grouped) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(top = 55.dp, bottom = 24.dp).iosBottomSafeArea(),
            ) {
                error?.let {
                    T(it, IosFont.footnote, Theme.Text.destructive, Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
                }
                IosSection(header = "Task") {
                    FormInputField("Title", title, { title = it }, placeholder = "e.g. Draft release notes")
                    FormInputField("Details", description, { description = it }, placeholder = "Optional task instructions", singleLine = false, minHeight = 64.dp, separator = false)
                }
                IosSection(header = "Owner Bot") {
                    room.members.forEachIndexed { idx, m ->
                        IosRow(
                            separator = idx < room.members.lastIndex,
                            onClick = { ownerBotId = m.botId },
                        ) {
                            BotAvatarCircle(avatar = m.avatar, colorHex = m.color, size = 26.dp, seed = m.slug)
                            Spacer(Modifier.width(10.dp))
                            T("${m.name} (@${m.slug})", IosFont.body, Theme.Text.primary, Modifier.weight(1f), maxLines = 1)
                            if (ownerBotId == m.botId) Sym("checkmark", 15.dp, Theme.accent)
                        }
                    }
                }
            }
            NavBar(
                title = { NavTitle("Add Goal Task") },
                leading = { NavTextButton("Cancel") { onDismiss() } },
                trailing = {
                    NavTextButton("Add", prominent = true, enabled = !busy && title.trim().isNotEmpty()) {
                        val api = app.api ?: return@NavTextButton
                        busy = true
                        error = null
                        scope.launch {
                            try {
                                api.addRoomGoalTask(
                                    room.threadId,
                                    JsonValue.of(
                                        "title" to title.trim(),
                                        "description" to description.trim(),
                                        "ownerBotId" to ownerBotId,
                                    ),
                                )
                                app.bots.refresh(api)
                                onDismiss()
                            } catch (e: Throwable) {
                                error = e.message
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
            )
        }
    }
}

// MARK: - Bots & Rooms Directory Sheet + NavStack

internal object BotsNavPage {
    const val BOT_PREFIX = "bot:"
    const val NEW_BOT = "new_bot"
    const val NEW_ROOM = "new_room"
}

@Composable
fun BotsDirectorySheet(
    app: AppModel,
    /** New Room alone, [withBot] in it already, with no directory under it. */
    newRoom: Boolean = false,
    withBot: String? = null,
    /** New Bot alone: closed, it is back in the list it was asked from. */
    newBot: Boolean = false,
    onDismiss: () -> Unit,
) {
    val sheet = rememberSheetState()
    val scope = rememberCoroutineScope()
    val path = rememberNavPath()
    val edits = remember { BotEdits(app) }

    fun dismiss() {
        scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
    }

    IosSheet(onDismiss = onDismiss, state = sheet, background = Theme.Surface.grouped, grabber = false) {
        CompositionLocalProvider(
            LocalSectionFill provides Sys.tertiarySystemBackground,
        ) {
            Box(Modifier.fillMaxSize()) {
                NavStack(
                    path,
                    background = Theme.Surface.grouped,
                    root = {
                        if (newBot) CreateBotPage(
                            app = app,
                            onBack = ::dismiss,
                            onCreated = { bot ->
                                app.openBotChat(bot) { tid ->
                                    app.requestedPush = true
                                    app.requestedThreadId = tid
                                }
                            },
                            closes = true,
                        ) else if (newRoom) CreateRoomPage(
                            app = app,
                            onBack = ::dismiss,
                            onCreated = { tid ->
                                dismiss()
                                app.requestedPush = true
                                app.requestedThreadId = tid
                            },
                            withBot = withBot,
                            closes = true,
                        ) else BotsDirectoryRoot(
                            app = app,
                            onDismiss = ::dismiss,
                            onPush = { path.push(it) },
                            onOpenThread = { tid ->
                                dismiss()
                                app.requestedPush = true
                                app.requestedThreadId = tid
                            },
                        )
                    },
                    page = { id ->
                        BotsRoute(app, edits, id, onBack = { path.pop() }) { tid ->
                            dismiss()
                            app.requestedPush = true
                            app.requestedThreadId = tid
                        }
                    },
                )
            }
        }
    }
}

@Composable
fun BotsDirectoryPage(app: AppModel, initialPath: List<String> = emptyList(), onOpenThread: (String) -> Unit) {
    val subPath = rememberNavPath(initial = { initialPath })
    val edits = remember { BotEdits(app) }
    Box(Modifier.fillMaxSize()) {
        NavStack(
            subPath,
            background = Theme.Surface.grouped,
            root = {
                BotsDirectoryRoot(
                    app = app,
                    onDismiss = null,
                    onPush = { subPath.push(it) },
                    onOpenThread = onOpenThread,
                )
            },
            page = { id -> BotsRoute(app, edits, id, onBack = { subPath.pop() }, onOpenThread) },
        )
    }
}

/** A page of the directory, in its sheet and in the settings alike. */
@Composable
private fun BotsRoute(app: AppModel, edits: BotEdits, id: String, onBack: () -> Unit, onOpenThread: (String) -> Unit) {
    @Composable
    fun Of(botId: String, page: @Composable (BotProfile) -> Unit) {
        val bot = app.bots.bot(botId)
        if (bot != null) return page(bot)
        Box(Modifier.fillMaxSize().background(Theme.Surface.grouped), contentAlignment = Alignment.Center) {
            T("Bot not found", IosFont.body, Sys.secondaryLabel)
        }
    }
    val behind = BotSubPage.botOf(id)
    when {
        BotLifePage.handles(id) -> BotLifePage.View(app, id, onBack)
        behind != null -> Of(behind) { BotSubPage.View(app, id, edits.of(it), onBack) }
        // Made, it is in its chat.
        id == BotsNavPage.NEW_BOT -> CreateBotPage(app, onBack, onCreated = { bot -> app.openBotChat(bot, onOpenThread) })
        id == BotsNavPage.NEW_ROOM -> CreateRoomPage(app = app, onBack = onBack, onCreated = onOpenThread)
        id.startsWith(BotsNavPage.BOT_PREFIX) -> Of(id.removePrefix(BotsNavPage.BOT_PREFIX)) { BotPage(app, edits, it, onBack, onOpenThread) }
    }
}

/** A bot's own chat, made first where it has none yet. */
internal fun AppModel.openBotChat(bot: BotProfile, open: (String) -> Unit) {
    bot.dmThreadId?.let { return open(it) }
    val api = api ?: return
    scope.launch {
        try {
            val tid = api.openBotDM(bot.id)
            bots.scheduleRefresh(api)
            open(tid)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            // The bot is made all the same, and its row opens its chat.
        }
    }
}

@Composable
private fun BotsDirectoryRoot(
    app: AppModel,
    onDismiss: (() -> Unit)?,
    onPush: (String) -> Unit,
    onOpenThread: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val nav = LocalNav.current
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<BotProfile?>(null) }
    var ordering by remember { mutableStateOf(false) }
    var applicant by remember { mutableStateOf<BotProposal?>(null) }
    var note by remember { mutableStateOf<UndoNote?>(null) }

    LaunchedEffect(app.api) {
        app.bots.refresh(app.api)
    }

    fun deleteBot(bot: BotProfile) {
        val api = app.api ?: return
        if (bot.isDefault) return
        busy = true
        errorText = null
        scope.launch {
            try {
                api.deleteBot(bot.id)
                app.bots.refresh(api)
            } catch (e: Throwable) {
                errorText = e.message
            } finally {
                busy = false
            }
        }
    }

    fun openDM(bot: BotProfile) {
        bot.dmThreadId?.let { onOpenThread(it); return }
        val api = app.api ?: return
        busy = true
        errorText = null
        scope.launch {
            try {
                val tid = api.openBotDM(bot.id)
                app.bots.refresh(api)
                onOpenThread(tid)
            } catch (e: Throwable) {
                errorText = e.message
            } finally {
                busy = false
            }
        }
    }

    fun newChat(bot: BotProfile) {
        busy = true
        errorText = null
        scope.launch {
            try {
                onOpenThread(BotNewChat.start(app, bot))
            } catch (e: Throwable) {
                errorText = e.message
            } finally {
                busy = false
            }
        }
    }

    fun hire(p: BotProposal) {
        val api = app.api ?: return
        if (busy) return
        busy = true
        errorText = null
        scope.launch {
            try {
                app.bots.hire(p, emptyMap(), api)?.let(onOpenThread)
            } catch (e: Throwable) {
                errorText = e.message
            } finally {
                busy = false
            }
        }
    }

    fun refuse(p: BotProposal) {
        Haptics.selection()
        app.bots.refuse(p, app.api) { note = it }
    }

    fun deleteRoom(threadId: String) {
        val api = app.api ?: return
        busy = true
        errorText = null
        scope.launch {
            try {
                api.deleteRoom(threadId, deleteThread = false)
                app.bots.refresh(api)
            } catch (e: Throwable) {
                errorText = e.message
            } finally {
                busy = false
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Theme.Surface.grouped)) {
        Column(
            Modifier.fillMaxSize().glassSource().verticalScroll(rememberScrollState())
                .padding(top = 66.dp, bottom = 24.dp).iosBottomSafeArea(),
        ) {
            errorText?.let {
                T(it, IosFont.footnote, Theme.Text.destructive, Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
            }

            app.bots.listError?.let { reason ->
                IosSection {
                    IosRow(separator = true) { T(reason, IosFont.footnote, Sys.secondaryLabel) }
                    IosRow(
                        onClick = {
                            if (!busy) {
                                busy = true
                                scope.launch {
                                    try {
                                        app.bots.refresh(app.api)
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        },
                        separator = false,
                    ) { T("Try Again", IosFont.body, Theme.accent) }
                }
            }

            val pending = app.bots.pendingProposals
            if (pending.isNotEmpty()) {
                IosSection(header = "Applicants") {
                    pending.forEachIndexed { idx, p ->
                        key(p.id) {
                            ApplicantRow(p, busy, separator = idx < pending.lastIndex, onOpen = { applicant = p }, onHire = { hire(p) }, onRefuse = { refuse(p) })
                        }
                    }
                }
            }

            IosSection(header = "Bots") {
                app.bots.bots.forEach { bot ->
                    BotDirectoryRow(
                        app = app,
                        bot = bot,
                        mood = app.botMood(bot),
                        busy = busy,
                        onOpen = { onPush(BotsNavPage.BOT_PREFIX + bot.id) },
                        onOpenDM = { openDM(bot) },
                        onNewChat = { newChat(bot) },
                        onPastChat = onOpenThread,
                        onDelete = { pendingDelete = bot },
                    )
                }
                NewRow("New Bot") { onPush(BotsNavPage.NEW_BOT) }
            }

            IosSection(header = "Rooms") {
                app.bots.rooms.forEach { room ->
                    key(room.threadId) {
                        SwipeRow(
                            trailing = listOf(SwipeAction("Delete", "trash", Sys.red) { deleteRoom(room.threadId) }),
                            // Nothing brings a room back: it takes the tap.
                            fullSwipe = false,
                        ) {
                            IosRow(
                                Modifier.background(LocalSectionFill.current ?: Theme.Surface.cell),
                                onClick = { onOpenThread(room.threadId) },
                                separator = true,
                            ) {
                                Box(
                                    Modifier.size(36.dp).clip(CircleShape).background(Theme.Palette.pillHover),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Sym("person.2", 15.dp, Theme.Text.secondary)
                                }
                                Spacer(Modifier.width(SettingsGrid.rowGapX))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(SettingsGrid.subtitleGapY)) {
                                    T(room.title, IosFont.body, Theme.Text.primary, maxLines = 1, verbatim = true)
                                    val slugs = room.members.joinToString(", ") { "@${it.slug}" }
                                    T(
                                        "$slugs${if (room.paused) " · ${L10n.tr("Paused")}" else ""}",
                                        IosFont.footnote,
                                        Sys.secondaryLabel,
                                        maxLines = 1,
                                    )
                                }
                                Disclosure()
                            }
                        }
                    }
                }
                NewRow("New Bot Room", app.bots.bots.isNotEmpty()) { onPush(BotsNavPage.NEW_ROOM) }
            }

            BotPositionsSection(app)
        }

        NavBar(
            title = { NavTitle("Bots & Rooms") },
            modifier = Modifier.consumeWindowInsets(WindowInsets.statusBars),
            scrollEdge = Theme.Surface.grouped,
            inSheet = true,
            leading = {
                if (onDismiss == null && nav?.canPop == true) {
                    NavCircleButton("chevron.left", "Back") { nav.pop() }
                }
            },
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (app.canOrderBots) NavCircleButton("arrow.up.arrow.down", "Arrange Bots") { ordering = true }
                    if (onDismiss != null) NavTextButton("Done") { onDismiss() }
                }
            },
        )
        NoteToast(note, Modifier.align(Alignment.BottomCenter).iosBottomSafeArea()) { note = null }
    }

    applicant?.let { p -> BotApplicantSheet(app, p, onHired = onOpenThread, onRefused = { note = it }) { applicant = null } }
    if (ordering) BotsOrderView(app) { ordering = false }
    pendingDelete?.let { bot ->
        BotDeleteConfirmation(bot, onDelete = { deleteBot(bot) }, onDismiss = { pendingDelete = null })
    }
}

/** An applicant: tap for its sheet, swipe or press long to answer at once. */
@Composable
private fun ApplicantRow(p: BotProposal, busy: Boolean, separator: Boolean, onOpen: () -> Unit, onHire: () -> Unit, onRefuse: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val anchor = rememberContextMenuAnchor()
    val fill = LocalSectionFill.current ?: Theme.Surface.cell
    Box(Modifier.contextMenuAnchor(anchor)) {
        SwipeRow(trailing = listOf(SwipeAction("Not needed", "xmark", Theme.Swipe.neutral) { onRefuse() }), fullSwipe = false) {
            BotApplicantRow(p, Modifier.background(fill), separator, onLongClick = { Haptics.impact(Haptics.Impact.Medium); menu = true }, onClick = onOpen)
        }
        IosContextMenu(menu, { menu = false }, listOf(
            MenuItem("Hire", "checkmark", enabled = !busy) { onHire() },
            MenuItem("Not needed", "xmark", enabled = !busy) { onRefuse() },
        ), anchor, previewBackground = fill) {
            BotApplicantRow(p, separator = false) {}
        }
    }
}

/** Every "Delete Bot" asks first: the list's swipe and menu, and the bot's own page. */
@Composable
internal fun BotDeleteConfirmation(bot: BotProfile, onDelete: () -> Unit, onDismiss: () -> Unit) {
    IosConfirmationDialog(
        title = "Delete “${bot.name}”?",
        message = BOT_DELETE_MESSAGE,
        buttons = listOf(
            AlertButton("Cancel", AlertButton.Role.Cancel),
            AlertButton("Delete Bot", AlertButton.Role.Destructive) { onDelete() },
        ),
        onDismiss = onDismiss,
    )
}

internal const val BOT_DELETE_MESSAGE = "It leaves its rooms and group chats. Its 1:1 chat stays in your threads."

/** The row that makes one more, its words under the names above it. */
@Composable
private fun NewRow(title: String, enabled: Boolean = true, onClick: () -> Unit) {
    val color = if (enabled) Theme.accent else Sys.tertiaryLabel
    IosRow(onClick = { if (enabled) onClick() }, separator = false) {
        Box(Modifier.width(36.dp), contentAlignment = Alignment.Center) { Sym("plus", 18.dp, color) }
        Spacer(Modifier.width(SettingsGrid.rowGapX))
        T(title, IosFont.body, color)
    }
}

/**
 * A bot in the directory: tap opens it; a non-default bot also swipes to
 * Delete, and a long press opens its menu (Open 1:1 Chat, Delete Bot). Both
 * deletes ask first.
 */
@Composable
private fun BotDirectoryRow(
    app: AppModel,
    bot: BotProfile,
    mood: BotMood,
    busy: Boolean,
    onOpen: () -> Unit,
    onOpenDM: () -> Unit,
    onNewChat: () -> Unit,
    onPastChat: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    // Looked up as the menu opens. The default bot's are Alma's own past
    // conversations.
    var past by remember(bot.id) { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(menu) {
        if (!menu) return@LaunchedEffect
        past = if (bot.isDefault) {
            runCatching { app.api?.personalPast() }.getOrNull()?.take(BotNewChat.PAST_MAX)
                ?.map { it.threadId to it.title.ifEmpty { "New Chat" } } ?: past
        } else {
            BotNewChat.past(bot, app.threads).map { it.id to BotNewChat.title(it.title, bot) }
        }
    }
    val anchor = rememberContextMenuAnchor()
    val runs = app.botRuns(bot.name, bot.model, bot.dmThreadId)
    Box(Modifier.contextMenuAnchor(anchor)) {
        SwipeRow(
            trailing = if (bot.isDefault) emptyList() else listOf(
                SwipeAction("Delete", "trash", Sys.red) { Haptics.impact(Haptics.Impact.Medium); onDelete() },
            ),
            // A bot is deleted by tapping Delete, never by the swipe alone.
            fullSwipe = false,
        ) {
            BotDirectoryRowContent(
                bot, runs, mood, busy,
                Modifier.background(LocalSectionFill.current ?: Theme.Surface.cell),
                onOpen, onOpenDM,
                onLongClick = { Haptics.impact(Haptics.Impact.Medium); menu = true },
                separator = true,
            )
        }
        IosContextMenu(menu, { menu = false }, listOfNotNull(
            MenuItem("Open 1:1 Chat", "bubble.left", enabled = !busy && bot.enabled) { onOpenDM() },
            MenuItem("New Chat", "square.and.pencil", enabled = !busy && bot.enabled) { onNewChat() },
            if (past.isNotEmpty()) MenuItem("Past Chats", "clock.arrow.circlepath", children = past.map { (id, title) ->
                MenuItem(title, "bubble.left") { onPastChat(id) }
            }) else null,
            if (!bot.isDefault) MenuItem("Delete Bot", "trash", destructive = true) { onDelete() } else null,
        ), anchor, previewBackground = LocalSectionFill.current ?: Theme.Surface.cell) {
            BotDirectoryRowContent(bot, runs, mood, busy, Modifier, onOpen = {}, onOpenDM = {}, onLongClick = null, separator = false)
        }
    }
}

@Composable
private fun BotDirectoryRowContent(
    bot: BotProfile,
    runs: String?,
    mood: BotMood,
    busy: Boolean,
    modifier: Modifier,
    onOpen: () -> Unit,
    onOpenDM: () -> Unit,
    onLongClick: (() -> Unit)?,
    separator: Boolean,
) {
    IosRow(
        modifier,
        onClick = onOpen,
        onLongClick = onLongClick,
        separator = separator,
    ) {
        BotAvatarCircle(bot.avatar, bot.color, 36.dp, bot.slug, modifier = Modifier.alpha(if (bot.enabled) 1f else 0.5f), mood = mood)
        Spacer(Modifier.width(SettingsGrid.rowGapX))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(SettingsGrid.subtitleGapY)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                T(bot.name, IosFont.body, Theme.Text.primary, Modifier.weight(1f, fill = false), maxLines = 1, verbatim = true)
                if (bot.isDefault) T("Default", IosFont.footnote, Theme.Text.secondary, maxLines = 1)
                if (!bot.enabled) T("Off", IosFont.footnote, Theme.Text.secondary, maxLines = 1)
            }
            // The harness and model come before the description, which wraps.
            T(
                listOfNotNull("@${bot.slug}", runs, bot.description.ifEmpty { null }).joinToString(" · "),
                IosFont.footnote, Theme.Text.secondary, maxLines = 2, verbatim = true,
            )
        }
        Spacer(Modifier.width(SettingsGrid.trailingMinX))
        val chat = L10n.tr("Chat with %@").replace("%@", bot.name)
        Box(
            Modifier.size(34.dp).alpha(if (bot.enabled) 1f else 0.4f)
                .semantics { contentDescription = chat }
                .pressable(enabled = !busy && bot.enabled) {
                    Haptics.selection()
                    onOpenDM()
                },
            contentAlignment = Alignment.Center,
        ) { Sym("bubble.left", 16.dp, Theme.Text.secondary) }
        Spacer(Modifier.width(SettingsGrid.accessoryGapX))
        Disclosure()
    }
}

// MARK: - Joining a group chat, binding a chat

@Composable
internal fun JoinGroupSheet(app: AppModel, bot: BotProfile, onJoined: () -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf("on_mention") }
    var platform by remember { mutableStateOf("telegram") }
    var manualTargetId by remember { mutableStateOf("") }
    var manualName by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun join(targetKind: String, plat: String, targetId: String, targetName: String) {
        val api = app.api ?: return
        busy = true
        error = null
        scope.launch {
            try {
                api.joinBotGroup(
                    bot.id,
                    JsonValue.of(
                        "targetKind" to targetKind,
                        "platform" to plat,
                        "targetId" to targetId,
                        "targetName" to targetName.ifEmpty { targetId },
                        "mode" to mode,
                    ),
                )
                app.bots.refresh(api)
                onJoined()
                onDismiss()
            } catch (e: Throwable) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }

    IosSheet(onDismiss, rememberSheetState(skipPartiallyExpanded = false), twoDetents = true, background = Theme.Surface.grouped) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(top = 55.dp, bottom = 24.dp).iosBottomSafeArea(),
            ) {
                error?.let {
                    T(it, IosFont.footnote, Theme.Text.destructive, Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
                }
                IosSection(header = "Participation Mode") {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        SegmentedPicker(
                            listOf("on_mention", "active", "silent"),
                            mode,
                            { when (it) { "active" -> "Active"; "silent" -> "Silent"; else -> "On @mention" } },
                            { mode = it },
                        )
                    }
                }
                if (app.bots.groupTargets.isNotEmpty()) {
                    IosSection(header = "Known Groups & Team Channels") {
                        app.bots.groupTargets.forEachIndexed { idx, target ->
                            IosRow(
                                separator = idx < app.bots.groupTargets.lastIndex,
                                onClick = {
                                    if (!busy) join(target.targetKind, target.platform, target.targetId, target.targetName)
                                },
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    T(target.targetName, IosFont.body, Theme.Text.primary, maxLines = 1, verbatim = true)
                                    T("${botPlatformLabel(target.platform)} · ${botTargetKindLabel(target.targetKind)}", IosFont.caption, Sys.secondaryLabel, maxLines = 1)
                                }
                                Sym("plus", 15.dp, Theme.accent)
                            }
                        }
                    }
                }
                IosSection(header = "External Group by ID") {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        SegmentedPicker(
                            listOf("telegram", "discord", "feishu", "weixin"),
                            platform,
                            {
                                when (it) {
                                    "telegram" -> "Telegram"
                                    "discord" -> "Discord"
                                    "feishu" -> "Feishu"
                                    else -> "WeChat"
                                }
                            },
                            { platform = it },
                        )
                    }
                    ListSeparator(Modifier.padding(horizontal = 16.dp))
                    FormInputField("Chat / Channel ID", manualTargetId, { manualTargetId = it }, placeholder = "-100123456789")
                    FormInputField("Display name (optional)", manualName, { manualName = it }, placeholder = "Product Squad")
                    IosRow(
                        onClick = {
                            val tid = manualTargetId.trim()
                            if (!busy && tid.isNotEmpty()) {
                                join("external_group", platform, tid, manualName.trim())
                            }
                        },
                        separator = false,
                    ) {
                        T(
                            "Join Group",
                            IosFont.body.copy(fontWeight = FontWeight.Medium),
                            if (manualTargetId.trim().isNotEmpty() && !busy) Theme.accent else Sys.tertiaryLabel,
                        )
                    }
                }
            }
            NavBar(
                title = { NavTitle("Join Group Chat") },
                leading = { NavTextButton("Cancel") { onDismiss() } },
            )
        }
    }
}

/**
 * The chats Alma knows (Telegram, Discord, Feishu, Lark, WeChat) to bind to
 * the bot; one bound to another bot shows its owner and moves here.
 */
@Composable
internal fun BindChannelSheet(
    app: AppModel,
    bot: BotProfile,
    bound: Set<String>,
    onBound: (BotProfile) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var platform by remember { mutableStateOf("feishu") }
    var chatId by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var showManual by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val chats = bindableChats(app.bots.groupTargets, bound)

    fun bind(plat: String, id: String, label: String) {
        val api = app.api ?: return
        busy = true
        error = null
        scope.launch {
            try {
                val updated = api.bindBotChannel(bot.id, plat, id, label)
                app.bots.refresh(api)
                onBound(updated)
                onDismiss()
            } catch (e: Throwable) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }

    IosSheet(onDismiss, rememberSheetState(skipPartiallyExpanded = false), twoDetents = true, background = Theme.Surface.grouped) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(top = 55.dp, bottom = 24.dp).iosBottomSafeArea(),
            ) {
                error?.let {
                    T(it, IosFont.footnote, Theme.Text.destructive, Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
                }
                if (chats.isEmpty()) {
                    T(
                        "No chats yet — message the Telegram, Discord, Feishu or WeChat bot first.",
                        IosFont.footnote,
                        Sys.secondaryLabel,
                        Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                } else {
                    IosSection {
                        chats.forEachIndexed { idx, t ->
                            val owner = app.bots.channelBindings
                                .firstOrNull { it.platform == t.platform && it.chatId == t.targetId && it.botId != bot.id }
                                ?.let { b -> app.bots.bot(b.botId)?.name }
                            IosRow(
                                separator = idx < chats.lastIndex,
                                onClick = { if (!busy) bind(t.platform, t.targetId, t.targetName) },
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    T(t.targetName, IosFont.body, Theme.Text.primary, maxLines = 1, verbatim = true)
                                    T(
                                        owner?.let { "${botPlatformLabel(t.platform)} · $it" } ?: botPlatformLabel(t.platform),
                                        IosFont.caption,
                                        Sys.secondaryLabel,
                                        maxLines = 1,
                                    )
                                }
                                Sym("plus", 15.dp, Theme.accent)
                            }
                        }
                    }
                }
                IosSection {
                    IosRow(onClick = { showManual = !showManual }, separator = showManual) {
                        T("Add by chat ID…", IosFont.body, Theme.accent, Modifier.weight(1f))
                        Sym(if (showManual) "chevron.up" else "chevron.down", 13.dp, Sys.tertiaryLabel)
                    }
                    if (showManual) {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                            SegmentedPicker(
                                listOf("telegram", "discord", "feishu", "lark", "weixin"),
                                platform,
                                { botPlatformLabel(it) },
                                { platform = it },
                            )
                        }
                        ListSeparator(Modifier.padding(horizontal = 16.dp))
                        FormInputField("Chat ID", chatId, { chatId = it }, placeholder = "oc_…")
                        FormInputField("Display name (optional)", name, { name = it })
                        IosRow(
                            onClick = {
                                val id = chatId.trim()
                                if (!busy && id.isNotEmpty()) bind(platform, id, name.trim())
                            },
                            separator = false,
                        ) {
                            T(
                                "Bind",
                                IosFont.body.copy(fontWeight = FontWeight.Medium),
                                if (chatId.trim().isNotEmpty() && !busy) Theme.accent else Sys.tertiaryLabel,
                            )
                        }
                    }
                }
            }
            NavBar(
                title = { NavTitle("Bind a Chat") },
                leading = { NavTextButton("Cancel") { onDismiss() } },
            )
        }
    }
}

/** The external chats (no team channels) a bot can take, minus its own. */
internal fun bindableChats(targets: List<GroupTarget>, bound: Set<String>): List<GroupTarget> =
    targets.filter { it.platform != "team" && it.targetKind != "team_channel" && "${it.platform}:${it.targetId}" !in bound }

// MARK: - Create Bot & Create Room Pages

/** The computer's role files, to search and take one for a new bot. A GitHub
 *  link in the search brings the role files behind it to the computer. */
@Composable
internal fun BotRoleSheet(
    api: AlmaApi?,
    files: BotRoleFiles,
    onFiles: (BotRoleFiles) -> Unit,
    picked: BotRole?,
    onDismiss: () -> Unit,
    onPick: (BotRole) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheet = rememberSheetState()
    var search by remember { mutableStateOf("") }
    val link = remember(files, search) { if (files.repositories == null) null else BotRole.repository(search) }
    val rows = remember(files, search) { if (link == null) BotRole.matching(search, files.roles) else emptyList() }
    var importing by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    fun close() {
        scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
    }
    fun change(remove: Boolean, repository: String) {
        if (api == null || importing || removing) return
        val asked = search
        if (remove) removing = true else importing = true
        failure = null
        scope.launch {
            try {
                onFiles(if (remove) api.removeBotRoles(repository) else api.importBotRoles(asked.trim()))
                if (search == asked) search = ""
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (search == asked) failure = BotRoleFiles.reason(e)
            } finally {
                importing = false
                removing = false
            }
        }
    }
    IosSheet(onDismiss = onDismiss, state = sheet, background = Theme.Surface.grouped, grabber = false) {
        Box(Modifier.fillMaxSize().background(Theme.Surface.grouped)) {
            LazyColumn(
                Modifier.fillMaxSize().glassSource(),
                contentPadding = PaddingValues(top = 122.dp, bottom = 24.dp),
            ) {
                items(rows, key = { it.file }) { r ->
                    IosRow(
                        onClick = {
                            onPick(r)
                            close()
                        },
                        separator = r != rows.last(),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            T(r.file, IosFont.body, Theme.Text.primary, maxLines = 1, verbatim = true)
                            if (r.summary.isNotEmpty()) T(r.summary, IosFont.caption, Sys.secondaryLabel, maxLines = 2, verbatim = true)
                        }
                        if (r == picked) {
                            Spacer(Modifier.width(10.dp))
                            Sym("checkmark", 15.dp, Theme.accent)
                        }
                    }
                }
                if (link != null) {
                    val here = files.has(link)
                    item(key = "import") {
                        BotRoleLinkRow(
                            if (here) "Update $link" else "Import $link",
                            if (here) "arrow.clockwise" else "arrow.down.circle", importing, separator = here,
                        ) { change(false, link) }
                    }
                    if (here) {
                        item(key = "remove") {
                            BotRoleLinkRow("Remove $link", "trash", removing, separator = false) { change(true, link) }
                        }
                    }
                    failure?.let {
                        item(key = "failure") {
                            T(it, IosFont.footnote, Theme.Text.destructive, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                        }
                    }
                } else if (rows.isEmpty()) {
                    item(key = "none") {
                        T(
                            if (files.roles.isEmpty() && search.isBlank()) "Paste a GitHub link to import role files" else "No results",
                            IosFont.subheadline, Theme.Text.secondary, Modifier.fillMaxWidth().padding(24.dp), align = TextAlign.Center,
                        )
                    }
                }
            }
            NavBar(
                title = { NavTitle("Role file") },
                modifier = Modifier.consumeWindowInsets(WindowInsets.statusBars),
                scrollEdge = Theme.Surface.grouped,
                inSheet = true,
                leading = { NavCircleButton("xmark", "Close") { close() } },
            )
            SearchField(
                search,
                {
                    search = it
                    failure = null
                },
                prompt = if (files.repositories == null) "Search" else "Search, or paste a GitHub link…",
                modifier = Modifier.padding(top = 62.dp, start = 16.dp, end = 16.dp),
            )
        }
    }
}

@Composable
private fun BotRoleLinkRow(title: String, icon: String, busy: Boolean, separator: Boolean, onClick: () -> Unit) {
    IosRow(onClick = onClick, separator = separator) {
        Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            if (busy) Spinner() else Sym(icon, 17.dp, Sys.secondaryLabel)
        }
        Spacer(Modifier.width(10.dp))
        T(title, IosFont.body, Theme.Text.primary, Modifier.weight(1f), maxLines = 1)
    }
}

@Composable
private fun CreateRoomPage(
    app: AppModel,
    onBack: () -> Unit,
    onCreated: (String) -> Unit,
    /** A bot in it from the start. */
    withBot: String? = null,
    /** On its own in the sheet: closes it, rather than going back. */
    closes: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    // A room is a group chat, as in any messenger: a name, which may be
    // left blank, and who is in it; you are always in it.
    var title by remember { mutableStateOf("") }
    val enabledBots = remember(app.bots.bots) { app.bots.bots.filter { it.enabled } }
    var picked by remember { mutableStateOf(listOfNotNull(withBot)) } // bot ids, in the order picked
    val pickedIds = picked.filter { id -> enabledBots.any { it.id == id } }
    val autoTitle = (botGroupRoomTitle(pickedIds.mapNotNull { id -> enabledBots.firstOrNull { it.id == id }?.name }))
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize().background(Theme.Surface.grouped)) {
        Column(
            Modifier.fillMaxSize().glassSource().verticalScroll(rememberScrollState())
                .padding(top = 66.dp, bottom = 24.dp).iosBottomSafeArea(),
        ) {
            error?.let {
                T(it, IosFont.footnote, Theme.Text.destructive, Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
            }
            IosSection {
                FormInputField("Name", title, { title = it }, placeholder = autoTitle.ifEmpty { "Room name" }, separator = false)
            }
            IosSection(header = "Members") {
                enabledBots.forEachIndexed { idx, bot ->
                    val selected = bot.id in picked
                    IosRow(
                        separator = idx < enabledBots.lastIndex,
                        onClick = {
                            picked = if (selected) picked - bot.id else picked + bot.id
                        },
                    ) {
                        BotAvatarCircle(avatar = bot.avatar, colorHex = bot.color, size = 28.dp, seed = bot.slug)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            T(bot.name, IosFont.body, Theme.Text.primary, maxLines = 1, verbatim = true)
                            T("@${bot.slug}", IosFont.caption, Sys.secondaryLabel, maxLines = 1)
                        }
                        Sym(if (selected) "checkmark.circle.fill" else "circle", 18.dp, if (selected) Theme.accent else Sys.tertiaryLabel)
                    }
                }
            }
        }

        NavBar(
            title = { NavTitle("New Bot Room") },
            modifier = Modifier.consumeWindowInsets(WindowInsets.statusBars),
            scrollEdge = Theme.Surface.grouped,
            inSheet = true,
            leading = { NavCircleButton(if (closes) "xmark" else "chevron.left", if (closes) "Close" else "Back") { onBack() } },
            trailing = {
                NavTextButton("Create", prominent = true, enabled = !busy && pickedIds.isNotEmpty()) {
                    val api = app.api ?: return@NavTextButton
                    busy = true
                    error = null
                    val body = mapOf<String, JsonValue>(
                        "title" to JsonValue.Str(title.trim().ifEmpty { autoTitle }),
                        "memberBotIds" to JsonValue.Arr(pickedIds.map { JsonValue.Str(it) }),
                    )
                    scope.launch {
                        try {
                            val room = api.createRoom(JsonValue.Obj(body))
                            app.bots.refresh(api)
                            onCreated(room.threadId)
                        } catch (e: Throwable) {
                            error = e.message
                        } finally {
                            busy = false
                        }
                    }
                }
            },
        )
    }
}
