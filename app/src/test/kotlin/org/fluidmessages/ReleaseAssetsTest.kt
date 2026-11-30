package org.fluidmessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The in-app updater downloads the release APK built for this phone's processor (app/build.gradle splits). */
class ReleaseAssetsTest {
    @Test fun eachPhoneGetsItsOwnApk() {
        // arm64-v8a keeps the names from before the split, so old links and Obtainium's filter still find it.
        assertEquals(listOf("FluidMessages-1.2.3.apk", "FluidMessages.apk", "FluidMessages-1.2.3-debug.apk"),
            ReleaseUpdates.assetNames("1.2.3", listOf("arm64-v8a", "armeabi-v7a", "armeabi")))
        assertEquals(listOf("FluidMessages-1.2.3-armeabi-v7a.apk", "FluidMessages-armeabi-v7a.apk", "FluidMessages-1.2.3-debug.apk"),
            ReleaseUpdates.assetNames("1.2.3", listOf("armeabi-v7a", "armeabi")))
        assertEquals(listOf("FluidMessages-1.2.3-x86_64.apk", "FluidMessages-x86_64.apk", "FluidMessages-1.2.3-debug.apk"),
            ReleaseUpdates.assetNames("1.2.3", listOf("x86_64", "x86", "arm64-v8a")))
        // A phone's best type comes first in Build.SUPPORTED_ABIS; unknown ones are skipped, never guessed.
        assertEquals("FluidMessages-1.2.3.apk", ReleaseUpdates.assetNames("1.2.3", listOf("riscv64", "arm64-v8a"))[0])
        assertTrue(ReleaseUpdates.assetNames("1.2.3", listOf("x86")).isEmpty())
        assertTrue(ReleaseUpdates.assetNames("1.2.3", emptyList()).isEmpty())
    }

    @Test fun obtainiumsFilterPicksOnlyArm64() {
        val filter = Regex("^FluidMessages-[0-9.]+\\.apk$")
        val names = ReleaseUpdates.ABIS.flatMap { ReleaseUpdates.assetNames("0.56.0", listOf(it)) }.distinct()
        assertEquals(listOf("FluidMessages-0.56.0.apk"), names.filter { filter.matches(it) })
    }
}
