// Over the composer of a chat whose folder was taken away (a worktree
// removed, a drive put out): which folder, and the chat put away. Without it
// the chat looked like every other one, and its next command ran somewhere
// else (GitHub: #1802). An agent that took its own worktree away may still be
// asked for the next thing, so the line can be closed. As iOS's
// AgentFolderGone.swift.

package me.yetone.alma.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.yetone.alma.design.IosFont
import me.yetone.alma.design.Sym
import me.yetone.alma.design.T
import me.yetone.alma.design.Theme
import me.yetone.alma.design.floatingChrome
import me.yetone.alma.design.pressable
import me.yetone.alma.support.ErrorText
import me.yetone.alma.support.Haptics
import me.yetone.alma.support.L10n

object FolderGone {
    /** A folder's own name, of a path of any system. */
    fun name(path: String): String = path.split('/', '\\').lastOrNull { it.isNotEmpty() } ?: path

    /** Whether the line stands over [pane]'s composer, [closed] being the
     *  folder it was last closed for. */
    fun shows(pane: HerdrPane, closed: String?): Boolean = pane.folderGone != null && pane.folderGone != closed
}

/** [archive] puts the chat away; null where the computer or the agent can't. */
@Composable
fun FolderGoneStrip(path: String, archive: (suspend () -> Unit)?, close: () -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var failure by remember(path) { mutableStateOf<String?>(null) }
    var busy by remember(path) { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().height(38.dp).floatingChrome(CircleShape).padding(start = 12.dp, end = 6.dp).testTag("folderGoneStrip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Sym("folder.badge.questionmark", 14.dp, Theme.Text.secondary)
        androidx.compose.material3.Text(
            failure ?: L10n.tr("The folder ${FolderGone.name(path)} is gone"),
            Modifier.weight(1f),
            color = Theme.Text.primary,
            style = IosFont.footnote.copy(fontWeight = FontWeight.Medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (archive != null) {
            Box(
                Modifier.height(30.dp).pressable(scale = 0.97f) {
                    if (busy) return@pressable
                    Haptics.selection()
                    busy = true
                    failure = null
                    scope.launch {
                        try {
                            archive()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            Haptics.notify(Haptics.Notify.Error)
                            failure = ErrorText.of(e, e.toString())
                        }
                        busy = false
                    }
                }.padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                T("Archive", IosFont.footnote.copy(fontWeight = FontWeight.SemiBold), Theme.accent, maxLines = 1)
            }
        }
        Box(Modifier.size(28.dp).pressable(scale = 0.9f) { Haptics.selection(); close() }, contentAlignment = Alignment.Center) {
            Sym("xmark", 11.dp, Theme.Text.tertiary)
        }
    }
}
