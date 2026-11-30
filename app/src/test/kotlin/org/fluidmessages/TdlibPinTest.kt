package org.fluidmessages

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * app/tdlib.properties: the TDLib commit, its release, the file, and its SHA-256, with the same rules scripts/fetch-tdlib
 * checks before it downloads or unpacks anything. The parsing here is the test's own copy of those rules.
 */
class TdlibPinTest {
    data class Pin(val commit: String, val release: String, val asset: String, val sha256: String)

    /** The pin, or a problem in words. Comments and blank lines are skipped; the last value of a key wins. */
    private fun parse(text: String): Pair<Pin?, String?> {
        val values = text.lines().map(String::trim).filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
        val commit = values["commit"].orEmpty()
        val release = values["release"].orEmpty()
        val asset = values["asset"].orEmpty()
        val sha = values["sha256"].orEmpty()
        return when {
            !Regex("[0-9a-f]{40}").matches(commit) -> null to "commit isn't a full 40-character commit"
            release != "tdlib-android-" + commit.take(12) -> null to "release should be tdlib-android-${commit.take(12)}"
            asset != "$release.zip" -> null to "asset should be $release.zip"
            !Regex("[0-9a-f]{64}").matches(sha) -> null to "sha256 isn't a SHA-256"
            else -> Pin(commit, release, asset, sha) to null
        }
    }

    private val good = """
        # comment
        commit=fb93d53452290a7d3baa471e0e527e2a81e3411d
        release=tdlib-android-fb93d5345229
        asset=tdlib-android-fb93d5345229.zip
        sha256=87264ea64304791f9fdff9c4da13b10d6c364a238c39b75d72bab48a44f2750c
    """.trimIndent()

    @Test fun rules() {
        assertNotNull(parse(good).first)
        assertTrue(parse(good.replace("commit=fb93d534", "commit=fb93d5")).second!!.contains("40-character"))
        assertTrue(parse(good.replace("release=tdlib-android-fb93d5345229", "release=tdlib-android-latest")).second!!.startsWith("release"))
        assertTrue(parse(good.replace("asset=tdlib-android-fb93d5345229.zip", "asset=other.zip")).second!!.startsWith("asset"))
        assertTrue(parse(good.replace("sha256=87264ea6", "sha256=87264EA6")).second!!.startsWith("sha256"))
        assertNull(parse(good).second)
    }

    @Test fun theCommittedPinIsValid() {
        val (pin, problem) = parse(File("tdlib.properties").readText())
        assertNull(problem)
        assertEquals("fb93d53452290a7d3baa471e0e527e2a81e3411d", pin!!.commit)
        // The workflow that builds it and the script that fetches it name the same release.
        assertTrue(File("../.github/workflows/tdlib-android.yml").readText().contains("tdlib-android-\$short"))
        assertTrue(File("../scripts/fetch-tdlib").readText().contains("app/tdlib.properties"))
        // What's unpacked (when a build has run) is this exact TDLib.
        val stamp = File("build/tdlib/.sha256")
        if (stamp.isFile) assertEquals(pin.sha256, stamp.readText().trim())
    }
}
