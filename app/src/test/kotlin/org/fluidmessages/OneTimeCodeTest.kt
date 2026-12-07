package org.fluidmessages

import org.junit.Assert.assertEquals
import org.junit.Test

/** The same fictional texts as FluidMessages Web's detector (server/one-time-code.js), so both agree. */
class OneTimeCodeTest {
    private val cases = listOf(
        "Your verification code is 482913. Do not share it." to "482913",
        "G-731205 is your sign-in code." to "731205",
        "Use 482 913 to log in to Example" to "482913",
        "Your code: K7Q2XM" to "K7Q2XM",
        "Your PIN is 4821" to "4821",
        "123456 is your one-time passcode" to "123456",
        "See you at 5:30, room 1204" to null,
        "Your order total is \$45.99, order 88213" to null,
        "Meeting moved to 2026, call 5550100123" to null,
        "Reply STOP to unsubscribe. Promo code SAVE20" to null,
        "Security alert: new sign-in on 12/06" to null,
        "Your code is 2026" to null,
        "https://example.com/verify?code=123456" to null,
        "Tap https://example.com/x to verify. Code 551204" to "551204",
        "lol ok" to null,
        "Call 555-0100 to confirm your appointment" to null
    )

    @Test fun findsSecurityCodesOnly() {
        for ((text, code) in cases) assertEquals(text, code, OneTimeCode.find(text))
    }
}
