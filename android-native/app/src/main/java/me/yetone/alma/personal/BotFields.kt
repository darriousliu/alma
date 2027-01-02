// What a bot's page, a new bot and an applicant's sheet share: the fields of a
// bot, its face to tap, and the model it runs on (iOS: BotFields.swift).

package me.yetone.alma.personal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.yetone.alma.app.AppModel
import me.yetone.alma.chat.ModelGroup
import me.yetone.alma.chat.ModelRowText
import me.yetone.alma.design.*
import me.yetone.alma.settings.BackgroundModel
import me.yetone.alma.settings.ChoiceRow
import me.yetone.alma.support.Haptics
import me.yetone.alma.support.JsonValue
import me.yetone.alma.support.L10n

/** The fields of a bot, as they are typed. */
internal data class BotDraft(
    val name: String = "",
    val slug: String = "",
    val avatar: String = "",
    val color: String = "",
    val description: String = "",
    /** Empty: the default model. */
    val model: String = "",
    /** Dollars a day; empty: no limit of its own. */
    val budget: String = "",
    val enabled: Boolean = true,
) {
    constructor(bot: BotProfile) : this(
        bot.name, bot.slug, bot.avatar.orEmpty(), bot.color.orEmpty(), bot.description,
        bot.model.orEmpty(), bot.dailyBudgetUsd?.let(::money).orEmpty(), bot.enabled,
    )

    constructor(p: BotProposal) : this(
        name = p.name, avatar = p.avatar.orEmpty(), color = p.color.orEmpty(),
        description = p.description, model = p.model.orEmpty(),
    )

    /** The budget typed: null for none; the second is false when it isn't an amount. */
    private val amount: Pair<Double?, Boolean>
        get() {
            val t = budget.trim { it in "$ \n" }.replace(',', '.')
            if (t.isEmpty()) return null to true
            val v = t.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: return null to false
            return v to true
        }

    /** As it is sent: trimmed, and where a field can't be left like that (no
     *  name, no handle, a budget that is no amount), as it was. */
    fun over(was: BotDraft): BotDraft = copy(
        name = name.trim().ifEmpty { was.name },
        slug = slug.trim().ifEmpty { was.slug },
        avatar = avatar.trim(),
        color = color.trim(),
        description = description.trim(),
        model = model.trim(),
        budget = amount.let { (v, valid) -> if (valid) v?.let(::money).orEmpty() else was.budget },
    )

    /** [new] came from the computer where [was] stood: what is untouched here
     *  follows it, what is typed stays. */
    fun rebased(was: BotDraft, new: BotDraft): BotDraft {
        fun <T> pick(f: (BotDraft) -> T): T = if (f(this) == f(was)) f(new) else f(this)
        return BotDraft(
            pick { it.name }, pick { it.slug }, pick { it.avatar }, pick { it.color },
            pick { it.description }, pick { it.model }, pick { it.budget }, pick { it.enabled },
        )
    }

    /** Only what changed, as the computer takes it. */
    fun patch(was: BotDraft): Map<String, JsonValue> {
        fun orNull(s: String): JsonValue = if (s.isEmpty()) JsonValue.Null else JsonValue.Str(s)
        return buildMap {
            if (name != was.name) put("name", JsonValue.Str(name))
            if (slug != was.slug) put("slug", JsonValue.Str(slug))
            if (avatar != was.avatar) put("avatar", orNull(avatar))
            if (color != was.color) put("color", orNull(color))
            if (description != was.description) put("description", JsonValue.Str(description))
            if (model != was.model) put("model", orNull(model))
            if (budget != was.budget) put("dailyBudgetUsd", amount.first?.let { JsonValue.Num(it) } ?: JsonValue.Null)
            if (enabled != was.enabled) put("enabled", JsonValue.Bool(enabled))
        }
    }

    /** Whether what differs from [was] is typed, not picked. */
    fun typedOver(was: BotDraft): Boolean =
        name != was.name || slug != was.slug || description != was.description || budget != was.budget

    companion object {
        /** 5 as "5", not "5.0". */
        fun money(v: Double): String =
            if (v == Math.rint(v) && Math.abs(v) < 1e9) v.toLong().toString() else v.toString()
    }
}

/** The bot's face, large; a tap opens what it can look like below it. */
@Composable
internal fun BotFaceButton(avatar: String, color: String, seed: String, open: Boolean, mood: BotMood? = null, toggle: () -> Unit) {
    val name = L10n.tr("Avatar")
    val state = L10n.tr(if (open) "Expanded" else "Collapsed")
    Box(
        Modifier
            .semantics(mergeDescendants = true) {
                contentDescription = name
                stateDescription = state
            }
            .pressable {
                Haptics.selection()
                toggle()
            }
            .padding(6.dp),
    ) {
        BotAvatarCircle(avatar, color.ifEmpty { BOT_AVATAR_DEFAULT_HEX }, 76.dp, seed, mood = mood)
        Box(
            Modifier.align(Alignment.BottomEnd).offset(4.dp, 2.dp).size(26.dp)
                .clip(CircleShape)
                .background(LocalSectionFill.current ?: Theme.Surface.cell)
                .border(0.75.dp, Theme.Surface.separator, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Sym(if (open) "checkmark" else "pencil", 11.dp, Theme.Text.primary) }
    }
}

/** What a bot can look like, a section of its own under its face. */
@Composable
internal fun BotLookSection(draft: BotDraft, seed: String, change: ((BotDraft) -> BotDraft) -> Unit) {
    IosSection {
        BotAvatarPicker(
            draft.avatar, { a -> change { it.copy(avatar = a) } },
            draft.color, { c -> change { it.copy(color = c) } },
            seed, preview = false,
        )
    }
}

/** What a bot does, as a field's name: "Role", which in other languages is not
 *  the word for a room member's role. */
internal val botRoleLabel: String get() = L10n.tr("Bot role").let { if (it == "Bot role") "Role" else it }

/** A field with its name before it, so one that is filled still says what it is. */
@Composable
internal fun BotField(
    title: String,
    wide: Boolean = false,
    separator: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
    content: @Composable () -> Unit,
) {
    IosRow(onClick = onClick, separator = separator) {
        Row(Modifier.weight(1f)) {
            T(title, IosFont.body, Theme.Text.primary, Modifier.width(if (wide) 104.dp else 64.dp).alignByBaseline(), maxLines = 1)
            Spacer(Modifier.width(SettingsGrid.rowGapX))
            Box(Modifier.weight(1f).alignByBaseline()) { content() }
        }
        trailing()
    }
}

/** Where to type in a [BotField]: plain, the row is its frame. */
@Composable
internal fun BotInput(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String = "",
    singleLine: Boolean = true,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    onFocus: (Boolean) -> Unit = {},
) {
    val said = L10n.tr(label)
    BasicTextField(
        value, onChange,
        Modifier.fillMaxWidth().semantics { contentDescription = said }.onFocusChanged { onFocus(it.isFocused) },
        singleLine = singleLine,
        maxLines = if (singleLine) 1 else 5,
        textStyle = IosFont.body.copy(color = Theme.Text.primary),
        keyboardOptions = keyboard,
        cursorBrush = SolidColor(Theme.accent),
        decorationBox = { field ->
            Box {
                if (value.isEmpty() && placeholder.isNotEmpty()) T(placeholder, IosFont.body, Theme.Text.tertiary, maxLines = 1)
                field()
            }
        },
    )
}

/** What the bot runs on, and the list behind it. */
@Composable
internal fun BotModelRow(app: AppModel, model: String, separator: Boolean = false, onPick: (String) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    BotField("Model", separator = separator, onClick = { picking = true }, trailing = {
        Spacer(Modifier.width(SettingsGrid.accessoryGapX))
        Disclosure()
    }) {
        if (model.isEmpty()) T("Default model", IosFont.body, Theme.Text.secondary, maxLines = 1)
        else T(BackgroundModel.name(model, app.models), IosFont.body, Theme.Text.primary, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, verbatim = true)
    }
    if (picking) BotModelSheet(app, model, { picking = false }, onPick)
}

/** The models a bot can run on, agents too; first the default one. */
@Composable
private fun BotModelSheet(app: AppModel, model: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val sheet = rememberSheetState()
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { app.refreshModels() }
    val shared = remember(app.models) { ModelRowText.sharedNames(app.models) }
    val groups = remember(app.models, app.settings.favoriteModels, query) { ModelGroup.of(app.models, app.settings.favoriteModels, query) }
    fun close() {
        scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
    }
    fun pick(id: String) {
        Haptics.selection()
        if (id != model) onPick(id)
        close()
    }

    IosSheet(onDismiss = onDismiss, state = sheet, background = Theme.Surface.grouped, grabber = false) {
        val fill = Sys.tertiarySystemBackground
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val searchBottom = maxOf(28.dp, navBottom + 4.dp)
        CompositionLocalProvider(LocalSectionFill provides fill) {
            Box(Modifier.fillMaxSize().background(Theme.Surface.grouped)) {
                // Only the rows near the screen are made: a list can be hundreds long.
                LazyColumn(
                    Modifier.fillMaxSize().glassSource(),
                    contentPadding = PaddingValues(top = 66.dp + SettingsGrid.rootTop, bottom = searchBottom + 48.dp + 12.dp),
                ) {
                    if (query.isBlank()) {
                        item("default") {
                            // Chosen once, and no longer offered.
                            val gone = model.takeIf { m -> m.isNotEmpty() && app.models.none { it.id == m } }
                            IosSection {
                                ChoiceRow("Default model", app.settings.defaultModel?.ifEmpty { null }?.let { BackgroundModel.name(it, app.models) }, model.isEmpty(), separator = gone != null) { pick("") }
                                if (gone != null) ChoiceRow(BackgroundModel.name(gone, app.models), null, true, separator = false) { close() }
                            }
                        }
                    }
                    if (groups.isEmpty() && query.isNotBlank()) {
                        item("nothing") {
                            T("No results", IosFont.subheadline, Theme.Text.secondary, Modifier.fillMaxWidth().padding(24.dp), align = TextAlign.Center)
                        }
                    }
                    groups.forEach { group ->
                        item("h:" + group.key) {
                            T(
                                group.title, IosFont.headline.medium, Theme.Text.secondary,
                                Modifier.padding(horizontal = SettingsGrid.pagePadX + SettingsGrid.cardPadX)
                                    .padding(top = SettingsGrid.headerTop, bottom = SettingsGrid.headerBottom),
                            )
                        }
                        val last = group.models.lastIndex
                        itemsIndexed(group.models, key = { _, m -> group.key + "/" + m.id }) { i, m ->
                            val text = ModelRowText.of(m, shared)
                            val top = if (i == 0) SettingsGrid.cardRadius else 0.dp
                            val bottom = if (i == last) SettingsGrid.cardRadius else 0.dp
                            Box(
                                Modifier.padding(horizontal = SettingsGrid.pagePadX)
                                    .clip(RoundedCornerShape(top, top, bottom, bottom)).background(fill),
                            ) {
                                ChoiceRow(text.title, text.detail, m.id == model, separator = i < last) { pick(m.id) }
                            }
                        }
                        item("e:" + group.key) { Spacer(Modifier.height(SettingsGrid.sectionGap)) }
                    }
                }
                // The soft scroll edge under the field, as in the model sheet.
                val edge = Theme.Surface.grouped
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(105.dp)
                        .background(Brush.verticalGradient(listOf(edge.copy(alpha = 0f), edge.copy(alpha = 0.9f)))),
                )
                SearchField(
                    query, { query = it }, "Search models",
                    Modifier.align(Alignment.BottomCenter).padding(horizontal = 28.dp).padding(bottom = searchBottom),
                    height = 48.dp,
                )
                NavBar(
                    title = { NavTitle("Model") },
                    modifier = Modifier.consumeWindowInsets(WindowInsets.statusBars),
                    scrollEdge = Theme.Surface.grouped,
                    inSheet = true,
                    leading = { NavCircleButton("xmark", "Close") { close() } },
                )
            }
        }
    }
}
