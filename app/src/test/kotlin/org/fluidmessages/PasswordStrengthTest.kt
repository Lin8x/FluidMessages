package org.fluidmessages

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class PasswordStrengthTest {
    /** The same cases server/strength.js passes in scripts/test-local. */
    @Test fun sharedCases() {
        val cases = JSONObject(javaClass.classLoader!!.getResource("password-strength.json")!!.readText()).getJSONArray("cases")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val password = case.getString("password")
            assertEquals(password, case.getDouble("bits"), Math.round(PasswordStrength.bits(password) * 100) / 100.0, 0.001)
            assertEquals(password, case.getInt("score"), PasswordStrength.score(password))
        }
    }
}
