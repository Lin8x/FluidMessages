package org.fluidmessages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.ln

/**
 * How hard a password would be to guess, for the meter under backup and sign-in passwords. A rough estimate in bits:
 * length times the size of the character groups used, after counting repeats ("aaaa") and runs ("1234", "abcd")
 * as one character, and capped low for very common passwords. server/strength.js has the same rules; both read
 * app/src/test/resources/password-strength.json.
 */
internal object PasswordStrength {
    val words = listOf("Very weak", "Weak", "Fair", "Strong", "Very strong")
    private val common = setOf("password", "passw0rd", "qwerty", "qwertyuiop", "letmein", "iloveyou", "admin", "welcome", "monkey",
        "dragon", "football", "baseball", "sunshine", "princess", "master", "shadow", "superman", "trustno1", "abc123", "123456",
        "12345678", "123456789", "1234567890", "111111", "000000", "654321", "fluidmessages", "secret", "login", "starwars")

    /** Estimated bits of guessing work. */
    @JvmStatic fun bits(password: String): Double {
        if (password.isEmpty()) return 0.0
        val points = password.codePoints().toArray()
        var pool = 0
        if (points.any { it in 'a'.code..'z'.code }) pool += 26
        if (points.any { it in 'A'.code..'Z'.code }) pool += 26
        if (points.any { it in '0'.code..'9'.code }) pool += 10
        if (points.any { it in 0x20..0x7E && !Character.isLetterOrDigit(it) }) pool += 33
        if (points.any { it > 0x7E }) pool += 100
        // Repeats and runs of three or more add little: count them as one character.
        var length = 0
        var index = 0
        while (index < points.size) {
            var end = index + 1
            val step = if (end < points.size) points[end] - points[index] else 0
            if (step in -1..1) while (end < points.size && points[end] - points[end - 1] == step) end++
            if (end - index < 3) end = index + 1
            length++
            index = end
        }
        val total = length * ln(pool.toDouble()) / ln(2.0)
        val plain = password.lowercase().trimEnd { it.isDigit() || it == '!' }
        return if (password.lowercase() in common || plain in common) minOf(total, 10.0) else total
    }

    /** 0 (very weak) to 4 (very strong). */
    @JvmStatic fun score(password: String): Int {
        val bits = bits(password)
        return when {
            bits < 28 -> 0
            bits < 36 -> 1
            bits < 60 -> 2
            bits < 80 -> 3
            else -> 4
        }
    }
}

/** A bar and its words under a new password: red when weak, green when strong. */
@Composable
internal fun PasswordMeter(password: String) {
    val score = PasswordStrength.score(password)
    val scheme = MaterialTheme.colorScheme
    val color = when (score) { 0, 1 -> scheme.error; 2 -> Color(0xFFC77700); else -> Color(0xFF2E7D32) }
    val words = "Strength: " + PasswordStrength.words[score] + if (score < 3) " · a few unrelated words make it much harder to guess" else ""
    Column(Modifier.fillMaxWidth().semantics { contentDescription = words }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LinearProgressIndicator(progress = { (score + 1) / 5f }, modifier = Modifier.fillMaxWidth(), color = color, trackColor = scheme.surfaceVariant)
        Text(words, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}
