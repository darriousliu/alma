package me.yetone.alma.artifacts

import org.junit.Assert.assertEquals
import org.junit.Test

/** GitHub: #1737 — a .txt or .epub out of the viewer and into a reader. */
class FileOutTest {
    @Test fun knownTypesPassThrough() {
        assertEquals("application/epub+zip", FileOut.opensAs("application/epub+zip", text = false))
        assertEquals("text/plain", FileOut.keptAs("text/plain"))
    }

    @Test fun aTextOfNoKnownTypeOpensAsText() {
        assertEquals("text/plain", FileOut.opensAs("", text = true)) // notes.log
        assertEquals("application/octet-stream", FileOut.opensAs("", text = false))
    }

    @Test fun aNameOfNoKnownTypeIsKeptAsItIs() {
        // "text/plain" would save it as "surge.conf.txt".
        assertEquals("application/octet-stream", FileOut.keptAs(""))
    }
}
