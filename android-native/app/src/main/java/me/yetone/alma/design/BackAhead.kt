package me.yetone.alma.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Keeps Back with [content] when the page under it is built anew for
 * another [page].
 *
 * The handler put in last is asked first. A computer picked in Settings
 * builds the page under Settings again, so that page's handlers went in
 * last, and Back walked through it while Settings stayed up
 * (GitHub: #1417). A handler is put in again when its lifecycle's owner is
 * another one. [content]'s are, once with the new page and once more after
 * its first frame: what the page builds while it is laid out puts its
 * handlers in then.
 */
@Composable
internal fun BackAhead(page: Any, content: @Composable () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val first = remember { page }
    var laidOut by remember(page) { mutableIntStateOf(0) }
    LaunchedEffect(page) {
        if (page == first) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        laidOut++
    }
    val again = remember(page, laidOut, owner) {
        object : LifecycleOwner {
            override val lifecycle get() = owner.lifecycle
        }
    }
    CompositionLocalProvider(LocalLifecycleOwner provides again, content = content)
}
