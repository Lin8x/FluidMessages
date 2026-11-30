package org.fluidmessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkCleanerTest {
    @Test
    fun matchesTheSharedVectors() {
        // The same cases FluidMessages Web's link-cleaner.js is checked against (scripts/test-local): [typed, sent] pairs.
        val text = javaClass.getResource("/link-clean-vectors.json")!!.readText()
        val pairs = Regex("""\[\s*"([^"]*)",\s*"([^"]*)"\s*]""").findAll(text).map { it.groupValues[1] to it.groupValues[2] }.toList()
        assertTrue(pairs.size >= 10)
        for ((typed, sent) in pairs) assertEquals(typed, sent, LinkCleaner.clean(typed))
    }
}
