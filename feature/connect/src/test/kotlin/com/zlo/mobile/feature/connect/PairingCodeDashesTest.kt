package com.zlo.mobile.feature.connect

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Test

class PairingCodeDashesTest {
    @Test
    fun drawsDashesAndKeepsTheCursorOnTheTypedCharacter() {
        for (raw in listOf("", "W", "W323", "W323S", "W323SQKV", "W323SQKV0", "W323SQKV0100")) {
            val t = PairingCodeDashes.filter(AnnotatedString(raw))
            assertEquals(raw.chunked(4).joinToString("-"), t.text.text)
            for (offset in 0..raw.length) {
                val shown = t.offsetMapping.originalToTransformed(offset)
                assertEquals("round trip $raw@$offset", offset, t.offsetMapping.transformedToOriginal(shown))
                // Everything before the cursor in the field is everything before it on screen.
                assertEquals(raw.take(offset), t.text.text.take(shown).filter { it != '-' })
            }
        }
    }
}
