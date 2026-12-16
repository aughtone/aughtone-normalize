package io.github.aughtone.normalize.unicode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A handful of [UnicodeScript] answers, on every target.
 *
 * Not a frozen corpus: a query answers from whichever release the library carries, and these may change
 * with it. `ScriptConformanceTest` checks every code point against the pinned files on the JVM.
 */
class UnicodeScriptTest {

    @Test
    fun scriptsAreNamedAsTheUcdSpellsThem() {
        assertEquals("Latin", UnicodeScript.of('A'.code))
        assertEquals("Greek", UnicodeScript.of(0x03B1))
        assertEquals("Han", UnicodeScript.of(0x4E00))
        assertEquals("Old_Italic", UnicodeScript.of(0x10300))
        assertEquals("Common", UnicodeScript.of('1'.code))
        assertEquals("Inherited", UnicodeScript.of(0x0301))
    }

    @Test
    fun anythingUnassignedIsUnknown() {
        assertEquals("Unknown", UnicodeScript.of(0x0378))
        assertEquals("Unknown", UnicodeScript.of(0xD800))
        assertEquals("Unknown", UnicodeScript.of(-1))
        assertEquals(setOf("Unknown"), UnicodeScript.extensionsOf(0x0378))
    }

    @Test
    fun extensionsNameEveryScriptACharacterIsUsedWith() {
        assertEquals("Common", UnicodeScript.of(0x30FC))
        assertEquals(setOf("Hiragana", "Katakana"), UnicodeScript.extensionsOf(0x30FC))
        assertEquals(setOf("Latin"), UnicodeScript.extensionsOf('A'.code))
        assertEquals(21, UnicodeScript.extensionsOf(0x0964).size)
    }

    @Test
    fun shortNamesAreIso15924() {
        assertEquals("Latn", UnicodeScript.shortNameOf("Latin"))
        assertEquals("Zyyy", UnicodeScript.shortNameOf("Common"))
        assertEquals("Zinh", UnicodeScript.shortNameOf("Inherited"))
        assertEquals("Zzzz", UnicodeScript.shortNameOf("Unknown"))
        assertNull(UnicodeScript.shortNameOf("Latn"))
    }

    @Test
    fun theReleaseIsReadFromTheTable() {
        assertEquals("17.0.0", UnicodeScript.UNICODE_VERSION)
    }
}
