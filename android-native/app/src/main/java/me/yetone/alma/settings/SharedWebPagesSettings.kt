// Settings → Shared Web Pages: manage active shared cards on the paired
// computer (view counts, passcode lock status, expiry, copy/share/open/stop)
// and configure the Share Server URL & optional API token.

package me.yetone.alma.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.yetone.alma.app.AppModel
import me.yetone.alma.chat.CardShareConfig
import me.yetone.alma.chat.CardShareInfo
import me.yetone.alma.chat.CardShareStore
import me.yetone.alma.chat.ShareActionChip
import me.yetone.alma.chat.ShareMetaBadge
import me.yetone.alma.chat.formatShareExpiry
import me.yetone.alma.chat.formatViewCount
import me.yetone.alma.design.AlertButton
import me.yetone.alma.design.IosConfirmationDialog
import me.yetone.alma.design.IosFont
import me.yetone.alma.design.IosRow
import me.yetone.alma.design.IosSection
import me.yetone.alma.design.LocalDark
import me.yetone.alma.design.LocalSectionFill
import me.yetone.alma.design.NavCircleButton
import me.yetone.alma.design.SettingsGrid
import me.yetone.alma.design.Spinner
import me.yetone.alma.design.SpinnerSize
import me.yetone.alma.design.SwipeAction
import me.yetone.alma.design.SwipeRow
import me.yetone.alma.design.Sys
import me.yetone.alma.design.T
import me.yetone.alma.design.Theme
import me.yetone.alma.support.ErrorText
import me.yetone.alma.support.Haptics
import me.yetone.alma.support.L10n

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SharedWebPagesSettings(app: AppModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dark = LocalDark.current
    val computer = app.pairing?.id
    val backend = app.backend(null) ?: app.api?.backend

    val shares = CardShareStore.sharesFor(computer)
    val cachedConfig = CardShareStore.configFor(computer)

    var loading by remember(computer) { mutableStateOf(!CardShareStore.isLoaded(computer)) }
    var refreshing by remember { mutableStateOf(false) }
    var sharesError by remember { mutableStateOf<String?>(null) }

    var config by remember(computer) { mutableStateOf(cachedConfig ?: CardShareConfig()) }
    var urlDraft by remember(computer) { mutableStateOf(cachedConfig?.shareServerUrl.orEmpty()) }
    var tokenDraft by remember(computer) { mutableStateOf("") }
    var savingConfig by remember { mutableStateOf(false) }
    var configSaved by remember { mutableStateOf(false) }
    var configError by remember { mutableStateOf<String?>(null) }

    var confirmingStop by remember { mutableStateOf<CardShareInfo?>(null) }
    var copiedSlug by remember { mutableStateOf<String?>(null) }

    val green = Color(0xFF10B981)
    val amber = if (dark) Color(0xFFF59E0B) else Color(0xFFD97706)

    suspend fun refreshAll(syncUrlDraft: Boolean = false) {
        val b = backend
        if (b == null) {
            loading = false
            sharesError = "Not connected"
            return
        }
        refreshing = true
        try {
            coroutineScope {
                val sharesJob = async { CardShareStore.refresh(b, computer) }
                val cfgJob = async { CardShareStore.loadConfig(b, computer) }
                val sharesOk = sharesJob.await()
                val cfgResult = cfgJob.await()
                sharesError = if (sharesOk) null else "Couldn't load shared web pages"
                cfgResult.onSuccess { loadedCfg ->
                    val prevUrl = config.shareServerUrl
                    config = loadedCfg
                    if (syncUrlDraft || urlDraft == prevUrl) {
                        urlDraft = loadedCfg.shareServerUrl
                    }
                    configError = null
                }.onFailure { err ->
                    configError = ErrorText.of(err, "Failed")
                }
            }
        } finally {
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(backend, computer) {
        refreshAll(syncUrlDraft = true)
    }

    LaunchedEffect(copiedSlug) {
        if (copiedSlug != null) {
            delay(1_800)
            copiedSlug = null
        }
    }

    LaunchedEffect(configSaved) {
        if (configSaved) {
            delay(2_000)
            configSaved = false
        }
    }

    fun copyUrl(share: CardShareInfo) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Alma Card URL", share.shareUrl))
        copiedSlug = share.slug
        Haptics.notify(Haptics.Notify.Success)
    }

    fun systemShare(share: CardShareInfo) {
        val title = share.title.ifBlank { L10n.tr("Interactive Card") }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, share.shareUrl)
        }
        runCatching {
            context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun openUrl(share: CardShareInfo) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(share.shareUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun saveServerConfig() {
        val b = backend ?: run { configError = "Not connected"; return }
        if (savingConfig) return
        val nextUrl = urlDraft.trim()
        val nextToken = tokenDraft.trim()
        savingConfig = true
        configError = null
        configSaved = false
        scope.launch {
            val res = CardShareStore.saveConfig(
                backend = b,
                computer = computer,
                shareServerUrl = if (nextUrl != config.shareServerUrl) nextUrl else null,
                shareToken = nextToken.takeIf { it.isNotEmpty() },
                clearToken = false,
            )
            res.onSuccess { updated ->
                config = updated
                urlDraft = updated.shareServerUrl
                tokenDraft = ""
                configSaved = true
                Haptics.notify(Haptics.Notify.Success)
            }.onFailure { err ->
                configError = ErrorText.of(err, "Failed")
                Haptics.notify(Haptics.Notify.Error)
            }
            savingConfig = false
        }
    }

    fun clearToken() {
        val b = backend ?: run { configError = "Not connected"; return }
        if (savingConfig) return
        savingConfig = true
        configError = null
        configSaved = false
        scope.launch {
            val res = CardShareStore.saveConfig(
                backend = b,
                computer = computer,
                clearToken = true,
            )
            res.onSuccess { updated ->
                config = updated
                tokenDraft = ""
                configSaved = true
                Haptics.notify(Haptics.Notify.Success)
            }.onFailure { err ->
                configError = ErrorText.of(err, "Failed")
                Haptics.notify(Haptics.Notify.Error)
            }
            savingConfig = false
        }
    }

    fun resetServerUrl() {
        val b = backend ?: run { configError = "Not connected"; return }
        if (savingConfig) return
        savingConfig = true
        configError = null
        configSaved = false
        scope.launch {
            val res = CardShareStore.saveConfig(
                backend = b,
                computer = computer,
                shareServerUrl = "",
            )
            res.onSuccess { updated ->
                config = updated
                urlDraft = updated.shareServerUrl
                configSaved = true
                Haptics.notify(Haptics.Notify.Success)
            }.onFailure { err ->
                configError = ErrorText.of(err, "Failed")
                Haptics.notify(Haptics.Notify.Error)
            }
            savingConfig = false
        }
    }

    SettingsListScaffold(
        title = "Shared Web Pages",
        trailing = {
            NavCircleButton(
                "arrow.clockwise",
                L10n.tr("Refresh"),
                enabled = !refreshing && backend != null,
            ) {
                scope.launch { refreshAll() }
            }
        },
        onRefresh = { refreshAll() },
    ) {
        item(key = "shares-section") {
            IosSection(header = "Shared Pages") {
                when {
                    loading && shares.isEmpty() -> {
                        Box(
                            Modifier.fillMaxWidth().padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) { Spinner() }
                    }
                    shares.isEmpty() -> {
                        IosRow(separator = false) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                T("No shared web pages yet", IosFont.body, Theme.Text.primary)
                                T(
                                    "Share any interactive card from a chat to publish it as a web page.",
                                    IosFont.footnote,
                                    Sys.secondaryLabel,
                                )
                            }
                        }
                    }
                    else -> {
                        shares.forEachIndexed { index, share ->
                            val isBusy = CardShareStore.isBusy(computer, share.sourceKey)
                            val itemError = CardShareStore.errorFor(computer, share.sourceKey)
                            val expiry = remember(share.expiresAt) { formatShareExpiry(share.expiresAt) }
                            val hasUpdate = remember(share.publishedHash, share.currentHash) { share.hasLocalUpdate() }
                            SwipeRow(
                                trailing = listOf(
                                    SwipeAction("Stop Sharing", "trash", Sys.red, stays = true) {
                                        confirmingStop = share
                                    },
                                ),
                                always = true,
                            ) {
                                IosRow(
                                    Modifier.background(LocalSectionFill.current ?: Theme.Surface.cell),
                                    separator = index < shares.lastIndex,
                                ) {
                                    Column(
                                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            T(
                                                share.title.ifBlank { "Untitled" },
                                                IosFont.body.copy(fontWeight = FontWeight.Medium),
                                                Theme.Text.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (isBusy) {
                                                Spacer(Modifier.width(8.dp))
                                                Spinner(SpinnerSize.mini)
                                            }
                                        }

                                        T(
                                            share.shareUrl,
                                            IosFont.caption.copy(fontFamily = FontFamily.Monospace),
                                            Sys.secondaryLabel,
                                            maxLines = 1,
                                            overflow = TextOverflow.MiddleEllipsis,
                                        )

                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            ShareMetaBadge(
                                                icon = "eye",
                                                text = formatViewCount(share.viewCount),
                                                tint = Theme.Text.secondary,
                                                bg = Theme.Surface.code,
                                            )
                                            if (share.isPasscodeProtected) {
                                                ShareMetaBadge(
                                                    icon = "lock.fill",
                                                    text = "Locked",
                                                    tint = green,
                                                    bg = green.copy(alpha = 0.14f),
                                                )
                                            }
                                            ShareMetaBadge(
                                                icon = "clock",
                                                text = expiry.text,
                                                tint = if (expiry.expired) Theme.Text.destructive else Theme.Text.secondary,
                                                bg = if (expiry.expired) Theme.Text.destructive.copy(alpha = 0.12f) else Theme.Surface.code,
                                            )
                                            if (hasUpdate) {
                                                ShareMetaBadge(
                                                    icon = "arrow.clockwise",
                                                    text = "Update available",
                                                    tint = amber,
                                                    bg = amber.copy(alpha = 0.14f),
                                                )
                                            }
                                        }

                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            val copied = copiedSlug == share.slug
                                            ShareActionChip(
                                                icon = if (copied) "checkmark" else "doc.on.doc",
                                                label = if (copied) "Copied" else "Copy",
                                            ) { copyUrl(share) }
                                            ShareActionChip(
                                                icon = "square.and.arrow.up",
                                                label = "Share",
                                            ) { systemShare(share) }
                                            ShareActionChip(
                                                icon = "globe",
                                                label = "Open",
                                            ) { openUrl(share) }
                                            ShareActionChip(
                                                icon = "trash",
                                                label = "Stop Sharing",
                                                destructive = true,
                                                enabled = !isBusy && backend != null,
                                            ) { confirmingStop = share }
                                        }

                                        if (!itemError.isNullOrEmpty()) {
                                            T(itemError, IosFont.footnote, Theme.Text.destructive)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        sharesError?.let { err ->
            item(key = "shares-error") {
                IosSection {
                    IosRow(separator = false) {
                        T(err, IosFont.footnote, Theme.Text.destructive)
                    }
                }
            }
        }

        item(key = "config-section") {
            val dirty = urlDraft.trim() != config.shareServerUrl || tokenDraft.trim().isNotEmpty()
            val canReset = config.shareServerUrl.isNotEmpty() ||
                (urlDraft.trim().isNotEmpty() && urlDraft.trim() != config.defaultShareServerUrl)

            IosSection(
                header = "Share Server",
                footer = "Defaults to https://share.alma.now. Set a custom URL and optional API token for a self-hosted share server.",
            ) {
                ShareConfigFieldRow(
                    label = "Server URL",
                    value = urlDraft,
                    onChange = { urlDraft = it; configSaved = false },
                    placeholder = config.defaultShareServerUrl,
                    url = true,
                    onDone = { if (dirty) saveServerConfig() },
                )

                ShareConfigFieldRow(
                    label = "API Token",
                    badge = if (config.hasToken) "Configured" else null,
                    badgeColor = green,
                    value = tokenDraft,
                    onChange = { tokenDraft = it; configSaved = false },
                    placeholder = if (config.hasToken) "Replace API Token (optional)" else "API Token (optional)",
                    secure = true,
                    onDone = { if (dirty) saveServerConfig() },
                )

                IosRow(
                    onClick = if (dirty && !savingConfig && backend != null) { { saveServerConfig() } } else null,
                    separator = config.hasToken || canReset,
                ) {
                    T(
                        "Save",
                        IosFont.body,
                        if (dirty && !savingConfig && backend != null) Theme.accent else Sys.tertiaryLabel,
                        Modifier.weight(1f),
                        maxLines = 1,
                    )
                    when {
                        savingConfig -> Spinner(SpinnerSize.mini)
                        configSaved -> T("Saved", IosFont.footnote.copy(fontWeight = FontWeight.Medium), green, maxLines = 1)
                    }
                }

                if (config.hasToken) {
                    IosRow(
                        onClick = if (!savingConfig && backend != null) { { clearToken() } } else null,
                        separator = canReset,
                    ) {
                        T(
                            "Clear Token",
                            IosFont.body,
                            if (!savingConfig && backend != null) Sys.red else Sys.tertiaryLabel,
                            maxLines = 1,
                        )
                    }
                }

                if (canReset) {
                    IosRow(
                        onClick = if (!savingConfig && backend != null) { { resetServerUrl() } } else null,
                        separator = false,
                    ) {
                        T(
                            "Reset to Default",
                            IosFont.body,
                            if (!savingConfig && backend != null) Theme.accent else Sys.tertiaryLabel,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        configError?.let { err ->
            item(key = "config-error") {
                IosSection {
                    IosRow(separator = false) {
                        T(err, IosFont.footnote, Theme.Text.destructive)
                    }
                }
            }
        }
    }

    confirmingStop?.let { target ->
        val displayTitle = target.title.ifBlank { L10n.tr("Untitled") }
        IosConfirmationDialog(
            title = "Stop sharing “$displayTitle”?",
            message = "The public link will stop working immediately.",
            buttons = listOf(
                AlertButton("Stop Sharing", AlertButton.Role.Destructive) {
                    confirmingStop = null
                    val b = backend ?: return@AlertButton
                    scope.launch {
                        val ok = CardShareStore.unshare(b, target.sourceKey, target.slug, computer)
                        if (ok) Haptics.impact() else Haptics.notify(Haptics.Notify.Error)
                    }
                },
                AlertButton("Cancel", AlertButton.Role.Cancel),
            ),
            onDismiss = { confirmingStop = null },
        )
    }
}

@Composable
private fun ShareConfigFieldRow(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    badge: String? = null,
    badgeColor: Color = Theme.accent,
    secure: Boolean = false,
    url: Boolean = false,
    separator: Boolean = true,
    onDone: () -> Unit = {},
) {
    IosRow(separator = separator, contentPadding = SettingsGrid.controlRowPadding) {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                T(label, IosFont.caption, Sys.secondaryLabel, maxLines = 1)
                if (badge != null) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(badgeColor.copy(alpha = 0.14f))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        T(badge, IosFont.caption2.copy(fontWeight = FontWeight.Medium), badgeColor, maxLines = 1)
                    }
                }
            }
            BasicTextField(
                value = value,
                onValueChange = { onChange(it.replace("\n", "")) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 28.dp),
                singleLine = true,
                textStyle = IosFont.body.copy(color = Theme.Text.primary),
                cursorBrush = SolidColor(Theme.accent),
                visualTransformation = if (secure) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = when {
                        secure -> KeyboardType.Password
                        url -> KeyboardType.Uri
                        else -> KeyboardType.Text
                    },
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { onDone() }),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            T(placeholder, IosFont.body, Sys.tertiaryLabel, maxLines = 1)
                        }
                        inner()
                    }
                },
            )
        }
    }
}
