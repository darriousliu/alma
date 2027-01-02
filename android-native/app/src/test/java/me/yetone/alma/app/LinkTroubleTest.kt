package me.yetone.alma.app

import me.yetone.alma.pairing.PairingPresence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What the phone says when it can't reach the computer (GitHub: #1798). */
class LinkTroubleTest {
    @Test fun thePhonesOwnNetworkIsNeverTheComputerBeingAway() {
        for (presence in listOf(PairingPresence.Online, PairingPresence.Offline, null)) for (blocks in listOf(true, false)) {
            assertEquals(LinkTrouble.PhoneOffline, LinkTrouble.settle(false, presence, blocks))
        }
    }

    @Test fun onlyTheRelaysAnswerSaysTheComputerIsAway() {
        assertEquals(LinkTrouble.ComputerAway, LinkTrouble.settle(true, PairingPresence.Offline, false))
        assertEquals(LinkTrouble.ComputerAway, LinkTrouble.settle(null, PairingPresence.Offline, false))
        assertNull(LinkTrouble.settle(true, null, false))
        assertNull(LinkTrouble.settle(true, PairingPresence.Online, false))
        // Its sign-in ran out: that has words of its own.
        assertNull(LinkTrouble.settle(true, PairingPresence.Offline, true))
    }

    @Test fun itIsOverOnlyWhenThatIsKnown() {
        assertTrue(LinkTrouble.over(LinkTrouble.PhoneOffline, true, null))
        assertFalse(LinkTrouble.over(LinkTrouble.PhoneOffline, null, null))
        assertFalse(LinkTrouble.over(LinkTrouble.PhoneOffline, false, null))
        assertTrue(LinkTrouble.over(LinkTrouble.ComputerAway, true, PairingPresence.Online))
        assertFalse(LinkTrouble.over(LinkTrouble.ComputerAway, true, PairingPresence.Offline))
        assertFalse(LinkTrouble.over(LinkTrouble.ComputerAway, true, null))
        assertFalse(LinkTrouble.over(null, true, PairingPresence.Online))
    }

    @Test fun theWordsAreTranslated() {
        val dir = listOf("src/main/assets/l10n", "app/src/main/assets/l10n").map(::File).first { it.isDirectory }
        for (lang in listOf("zh-Hans", "zh-Hant", "ko")) {
            val src = File(dir, "$lang.strings").readText()
            for (key in listOf(
                "No internet on this phone", " · Reconnects by itself", "The computer is offline", "%@ is offline",
                "Check that it's on and awake, connected to the internet, and running Alma.", "Last online %@",
                "Offline · last online %@", "Loads once this phone is online again", "Loads once the computer is back online",
            )) assertNotEquals("$lang: $key", -1, src.indexOf("\"$key\" = "))
        }
    }
}
