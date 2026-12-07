package org.fluidmessages

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Security and sign-in codes in texts ("Your verification code is 482913"): the code, for Copy code on the
 * notification and under the message. The same rules as FluidMessages Web (server/one-time-code.js).
 */
object OneTimeCode {
    private val HINT = Regex("""\b(code|codes|otp|passcode|pass code|pin|verification|verify|verifying|one[- ]time|2fa|two[- ]factor|""" +
        """login|log in|log-in|sign[- ]in|signin|security|authenticat\w*|confirm\w*|token|password|código|codigo|code de|mot de passe)\b""",
        RegexOption.IGNORE_CASE)
    // 4 to 8 digits, or 3+3 split by a space or dash ("482 913", "482-913"), not part of a longer number, a price,
    // a time, a date, or a link.
    private val DIGITS = Regex("""(?:(?<=\b[A-Z]-)|(?<![\d$€£¥.,:/#@\w-]))(\d{3}[ -]\d{3}|\d{4,8})(?![\d,%]|\.\d|:\d|/\d|-\d|\w)""")
    private val PROMO = Regex("""\b(promo|coupon|discount|voucher|gift ?card|referral|% off)\b""", RegexOption.IGNORE_CASE)
    // Letters and digits mixed, 6 to 8 long ("K7Q2XM"), right after "code" or "is".
    private val MIXED = Regex("""(?:code|is|:)\s*[:\-]?\s*([A-Z0-9]{6,8})\b""", RegexOption.IGNORE_CASE)

    /** The code in [text], or null when it doesn't look like a security or sign-in code. */
    @JvmStatic
    fun find(text: String?): String? {
        if (text.isNullOrBlank() || text.length > 600 || text.startsWith("FM1:") || text.startsWith("FM2:")) return null
        // Shop codes aren't security codes.
        if (PROMO.containsMatchIn(text)) return null
        if ("://" in text && !HINT.containsMatchIn(text.replace(Regex("""\S+://\S+"""), ""))) return null
        val hint = HINT.find(text) ?: return null
        val digits = DIGITS.findAll(text).map { it.groups[1]!! }.filterNot { year(it.value) }.toList()
        val mixed = MIXED.findAll(text).map { it.groups[1]!! }
            .filter { group -> group.value.any(Char::isDigit) && group.value.any(Char::isLetter) && group.value == group.value.uppercase() }.toList()
        val best = (digits + mixed).minByOrNull { kotlin.math.abs(it.range.first - hint.range.first) } ?: return null
        return best.value.replace(" ", "").replace("-", "")
    }

    private fun year(value: String) = value.length == 4 && value.toInt() in 1950..2100

    /** Puts [code] on the clipboard, marked sensitive so Android doesn't show it in its preview. */
    @JvmStatic
    fun copy(context: Context, code: String) {
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText("Code", code)
        clip.description.extras = PersistableBundle().apply {
            if (Build.VERSION.SDK_INT >= 33) putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            else putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        clipboard.setPrimaryClip(clip)
        // Android 13 and later show their own "Copied" note.
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Code copied", Toast.LENGTH_SHORT).show()
    }
}

/** "Copy code · 482913" under a received message with a security or sign-in code in it. */
@Composable
internal fun CopyCodeChip(text: String, foreground: Color) {
    val context = LocalContext.current
    val code = remember(text) { OneTimeCode.find(text) } ?: return
    Text("Copy code · $code", Modifier.padding(top = 6.dp).clip(RoundedCornerShape(16.dp))
        .background(foreground.copy(alpha = .16f)).clickable(role = Role.Button, onClickLabel = "Copy the code") { OneTimeCode.copy(context, code) }
        .heightIn(min = 36.dp).padding(horizontal = 14.dp, vertical = 8.dp), color = foreground, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
}
