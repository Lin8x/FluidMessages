package org.fluidmessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatSoundsTest {
    @Test
    fun syncValuesRoundTrip() {
        val choice = ChatSounds.decode("fluid|tone:content://media/1")
        assertEquals("fluid", choice.send)
        assertEquals("tone:content://media/1", choice.receive)
        assertEquals("fluid|tone:content://media/1", choice.encode())
        // FluidMessages Web's own sounds are kept as they are, so the item doesn't flip back and forth, but play the usual one.
        val web = ChatSounds.decode("pop|")
        assertEquals("pop", web.send)
        assertNull(web.receive)
        assertFalse(ChatSounds.playable("pop"))
        assertTrue(ChatSounds.playable("silent"))
        assertTrue(ChatSounds.decode("|").isEmpty)
        assertTrue(ChatSounds.decode("Bad Value|<x>").isEmpty)
    }

    @Test
    fun settingsSearchMatchesEverydayWords() {
        val themes = SettingsSearch("Themes and appearance", "Look and sound", "dark mode wallpaper", {})
        assertTrue(themes.matches("dark"))
        assertTrue(themes.matches("Dark Mode"))
        assertTrue(themes.matches("look wallpaper"))
        assertFalse(themes.matches("decoy"))
    }
}
