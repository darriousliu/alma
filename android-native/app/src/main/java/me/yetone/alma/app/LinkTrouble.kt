// Why the phone can't reach the computer, once somebody can tell. A computer
// that was shut down used to look like a slow connection: "Reconnecting ·
// 90s", for as long as the reader cared to wait (GitHub: #1798). The relay
// knows whether the computer is there, and the phone knows whether it has a
// network itself: neither may be taken for the other. Port of
// App/LinkTrouble.swift.

package me.yetone.alma.app

import android.content.Context
import android.net.ConnectivityManager
import me.yetone.alma.pairing.PairingPresence
import me.yetone.alma.support.Defaults
import me.yetone.alma.support.L10n
import me.yetone.alma.support.Platform

enum class LinkTrouble {
    /** The phone has no network: nothing is known about the computer. */
    PhoneOffline,

    /** The relay was reached and has no such computer. */
    ComputerAway;

    fun title(computer: String?): String = when {
        this == PhoneOffline -> L10n.tr("No internet on this phone")
        computer == null -> L10n.tr("The computer is offline")
        else -> L10n.tr("$computer is offline")
    }

    /** What to look at, at the computer; null where the title says it all. */
    fun caption(lastOnline: String?): String? {
        if (this != ComputerAway) return null
        val check = L10n.tr("Check that it's on and awake, connected to the internet, and running Alma.")
        return if (lastOnline == null) check else check + "\n" + L10n.tr("Last online $lastOnline")
    }

    companion object {
        /**
         * [phoneOnline] null: not known. [presence] null: the relay wasn't
         * asked or didn't answer. [signInBlocks]: the relay turned the
         * computer away, which has words of its own (RelaySignIn).
         */
        fun settle(phoneOnline: Boolean?, presence: PairingPresence?, signInBlocks: Boolean): LinkTrouble? = when {
            phoneOnline == false -> PhoneOffline
            signInBlocks -> null
            presence == PairingPresence.Offline -> ComputerAway
            else -> null
        }

        /** Whether what stood in the way is known to be gone. */
        fun over(was: LinkTrouble?, phoneOnline: Boolean?, presence: PairingPresence?): Boolean = when (was) {
            PhoneOffline -> phoneOnline == true
            ComputerAway -> presence == PairingPresence.Online
            null -> false
        }

        /** Whether the phone has a network at all. */
        fun phoneOnline(): Boolean? = runCatching {
            (Platform.context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).activeNetwork != null
        }.getOrNull()
    }
}

/** When this phone last knew each paired computer to be online. */
object LastOnline {
    private fun key(id: String) = "alma.lastOnline.$id"

    fun note(id: String, at: Long = System.currentTimeMillis()) = Defaults.set(key(id), at.toString())

    fun of(id: String): Long? = Defaults.string(key(id))?.toLongOrNull()

    fun forget(id: String) = Defaults.remove(key(id))

    /** "2 hours ago", or null when this phone never saw it online. */
    fun ago(id: String): String? = of(id)?.let { me.yetone.alma.threads.relative(minOf(it, System.currentTimeMillis())) }
}
