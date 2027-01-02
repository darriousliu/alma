// A new bot: a role to start from with one tap, a face, a name, what it does
// and what it runs on. Nothing but the name has to be filled in (iOS:
// BotCreateSheet.swift).

package me.yetone.alma.personal

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.yetone.alma.agents.AdvancedSection
import me.yetone.alma.app.AppModel
import me.yetone.alma.design.*
import me.yetone.alma.support.ErrorText
import me.yetone.alma.support.Haptics
import me.yetone.alma.support.JsonValue

/** What the form holds. A role to start from fills only what is empty, or what
 *  the last one filled: a name somebody typed stays. */
internal data class BotNewForm(
    val draft: BotDraft = BotDraft(),
    val template: BotTemplate? = null,
    val role: BotRole? = null,
    /** The look it opened with, and what was filled in since. */
    private val blank: BotDraft = draft,
    private val filled: BotDraft = draft,
) {
    /** Picked again, it is let go. */
    fun pick(t: BotTemplate): BotNewForm {
        val on = t.takeIf { it.id != template?.id }
        val d = if (on == null) blank else blank.copy(
            name = on.name, description = on.summary,
            avatar = on.avatar ?: blank.avatar, color = on.color ?: blank.color, model = on.model.orEmpty(),
        )
        return copy(template = on, role = null).fill(d)
    }

    fun pick(r: BotRole): BotNewForm {
        val on = r.takeIf { it != role }
        val d = if (on == null) blank else blank.copy(name = on.name, description = on.summary)
        return copy(template = null, role = on).fill(d)
    }

    /** The role file went with its repository. */
    fun dropMissing(files: BotRoleFiles): BotNewForm = if (role != null && role !in files.roles) copy(role = null) else this

    private fun fill(d: BotDraft): BotNewForm {
        fun put(f: (BotDraft) -> String): String = f(draft).let { if (it.isEmpty() || it == f(filled)) f(d) else it }
        return copy(
            draft = draft.copy(
                name = put { it.name }, description = put { it.description },
                avatar = put { it.avatar }, color = put { it.color }, model = put { it.model },
            ),
            filled = d,
        )
    }

    val ready: Boolean get() = draft.name.isNotBlank()

    /** What the new bot is made from; empty fields are the computer's to fill. */
    val body: Map<String, JsonValue>
        get() {
            val none = BotDraft(budget = draft.budget)
            val out = draft.over(none).patch(none)
            return if (template == null && role != null) out + ("role" to JsonValue.Str(role.file)) else out
        }

    companion object {
        fun random(): BotNewForm = BotNewForm(
            BotDraft(avatar = BotAvatarSpec(BotAvatarShape.entries.random(), BotAvatarExpr.CALM).token, color = BOT_AVATAR_PALETTE.random().hex),
        )
    }
}

@Composable
internal fun CreateBotPage(
    app: AppModel,
    onBack: () -> Unit,
    /** Told of the new bot as the page closes: a room adds it as a member. */
    onCreated: (BotProfile) -> Unit = {},
    /** On its own in the sheet: closes it, rather than going back. */
    closes: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    var form by remember { mutableStateOf(BotNewForm.random()) }
    var files by remember { mutableStateOf(BotRoleFiles()) }
    var pickingRole by remember { mutableStateOf(false) }
    var lookOpen by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun change(f: (BotDraft) -> BotDraft) {
        form = form.copy(draft = f(form.draft))
    }
    LaunchedEffect(app.api) {
        val api = app.api ?: return@LaunchedEffect
        try {
            files = api.botRoles()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Role files are an extra: the form is whole without them.
        }
    }
    LaunchedEffect(files) { form = form.dropMissing(files) }

    fun create() {
        val api = app.api ?: return
        if (busy || !form.ready) return
        busy = true
        error = null
        scope.launch {
            try {
                val made = form.template?.let { api.createBotFromTemplate(it.id, form.body) } ?: api.createBot(JsonValue.Obj(form.body))
                app.bots.put(made)
                app.bots.scheduleRefresh(api)
                onBack()
                onCreated(made)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Haptics.notify(Haptics.Notify.Error)
                error = ErrorText.of(e, "Couldn't create the bot.")
            } finally {
                busy = false
            }
        }
    }

    val draft = form.draft
    Box(Modifier.fillMaxSize().background(Theme.Surface.grouped)) {
        Column(
            Modifier.fillMaxSize().glassSource().verticalScroll(rememberScrollState())
                .padding(top = 66.dp, bottom = 24.dp).iosBottomSafeArea(),
        ) {
            if (app.bots.templates.isNotEmpty()) {
                TemplateStrip(app.bots.templates, form.template?.id) { form = form.pick(it) }
                Spacer(Modifier.height(SettingsGrid.sectionGap))
            }
            Box(Modifier.fillMaxWidth().padding(bottom = SettingsGrid.sectionGap), contentAlignment = Alignment.Center) {
                BotFaceButton(draft.avatar, draft.color, "new", lookOpen) { lookOpen = !lookOpen }
            }
            if (lookOpen) BotLookSection(draft, "new", ::change)
            IosSection {
                BotField("Name") { BotInput("Name", draft.name, { v -> change { it.copy(name = v) } }, "Name") }
                BotField(botRoleLabel) {
                    BotInput(botRoleLabel, draft.description, { v -> change { it.copy(description = v) } }, "What it is good at", singleLine = false)
                }
                BotModelRow(app, draft.model) { v -> change { it.copy(model = v) } }
            }
            error?.let { BotErrorFoot(it) }
            AdvancedSection(advanced, { advanced = !advanced }) {
                val roles = files.roles.isNotEmpty() || files.repositories != null
                BotField("Handle", wide = true, separator = roles) {
                    BotInput("Handle", draft.slug, { v -> change { it.copy(slug = v) } }, "Optional", keyboard = plainKeys)
                }
                if (roles) {
                    IosRow(onClick = { pickingRole = true }, separator = false) {
                        T("Role file", IosFont.body, Theme.Text.primary)
                        Spacer(Modifier.width(SettingsGrid.valueGapX))
                        T(form.role?.name.orEmpty(), IosFont.body, Theme.Text.secondary, Modifier.weight(1f), align = TextAlign.End, maxLines = 1, verbatim = true)
                        Spacer(Modifier.width(SettingsGrid.accessoryGapX))
                        Disclosure()
                    }
                }
            }
        }
        NavBar(
            title = { NavTitle("New Bot") },
            modifier = Modifier.consumeWindowInsets(WindowInsets.statusBars),
            scrollEdge = Theme.Surface.grouped,
            inSheet = true,
            leading = { NavCircleButton(if (closes) "xmark" else "chevron.left", if (closes) "Close" else "Back") { onBack() } },
            trailing = {
                if (busy) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Spinner() }
                else NavTextButton("Create", prominent = true, enabled = form.ready) { create() }
            },
        )
    }

    if (pickingRole) BotRoleSheet(app.api, files, onFiles = { files = it }, form.role, onDismiss = { pickingRole = false }) { form = form.pick(it) }
}

/** The roles to start from, in a row that runs to the screen's edges. */
@Composable
private fun TemplateStrip(templates: List<BotTemplate>, picked: String?, onPick: (BotTemplate) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = SettingsGrid.pagePadX),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        templates.forEach { t ->
            val on = t.id == picked
            Column(
                Modifier.width(76.dp)
                    .semantics(mergeDescendants = true) { selected = on }
                    .pressable {
                        Haptics.selection()
                        onPick(t)
                    }
                    .clip(RoundedCornerShape(16.dp)).background(if (on) Theme.Palette.pillHover else Color.Transparent)
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                BotAvatarCircle(t.avatar, t.color, 44.dp, t.id)
                T(t.name, IosFont.caption, if (on) Theme.Text.primary else Theme.Text.secondary, Modifier.padding(horizontal = 2.dp), maxLines = 1, align = TextAlign.Center, verbatim = true)
            }
        }
    }
}
