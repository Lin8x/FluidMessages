package org.fluidmessages

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every case in map-links.json; scripts/test-local runs the same file through server/map-links.js. */
class MapLinksTest {
    private val cases = JSONObject(javaClass.getResource("/map-links.json")!!.readText())

    @Test fun readsEveryKnownLink() {
        val read = cases.getJSONArray("read")
        for (i in 0 until read.length()) {
            val case = read.getJSONObject(i)
            val text = case.getString("text")
            val spot = MapLinks.find(text)
            if (case.optBoolean("none")) { assertNull(text, spot); continue }
            assertNotNull(text, spot)
            if (case.optBoolean("short")) { assertTrue(text, spot!!.short); continue }
            if (case.has("lat")) {
                assertEquals(text, case.getDouble("lat"), spot!!.latitude!!, 1e-9)
                assertEquals(text, case.getDouble("lon"), spot.longitude!!, 1e-9)
            } else assertNull(text, spot!!.latitude)
            assertEquals(text, case.optString("name"), spot.name)
        }
    }

    @Test fun writesEveryMapsApp() {
        val write = cases.getJSONArray("write")
        for (i in 0 until write.length()) {
            val case = write.getJSONObject(i)
            val spot = MapSpot(if (case.has("lat")) case.getDouble("lat") else null, if (case.has("lon")) case.getDouble("lon") else null,
                case.optString("name"), "")
            for (app in MapApp.entries) if (case.has(app.name)) assertEquals(app.name, case.getString(app.name), MapLinks.linkFor(spot, app))
        }
    }

    @Test fun ownLocationNoteHidesTheLink() {
        val text = "Here now\n📍 Location: https://www.openstreetmap.org/?mlat=1.000000&mlon=2.000000#map=17/1.000000/2.000000"
        assertEquals("Here now", locationNote(text, MapLinks.find(text)!!))
        assertEquals("", locationNote("48.8584, 2.2945", MapLinks.find("48.8584, 2.2945")!!))
    }
}
