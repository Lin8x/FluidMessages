package org.fluidmessages

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Telegram, through FluidMessages Web or from this phone. Telegram isn't an open standard: FluidMessages Web signs in
 * with Telegram's own protocol (server/telegram_client.py) and shows your cloud chats; this phone signs in with TDLib,
 * Telegram's own library (DirectTelegram), and adds Secret Chats, which are end-to-end encrypted and only on this phone.
 * Both sign in the same way, step by step: the phone number, the code, then the two-step password if there is one.
 *
 * The words and checks here are plain values, so they're tested on the JVM (TelegramTest).
 */
internal object TelegramSettings {
    /** On by default: new one-to-one Telegram chats started from FluidMessages are Secret Chats. */
    const val SECRET_DEFAULT = "telegramSecretDefault"
    const val SECRET_TITLE = "Start new chats as Secret Chats"
    const val SECRET_LINE = "Secret Chats are end-to-end encrypted and stay on this phone. New one-to-one chats you start " +
        "here become Secret Chats. They need Telegram connected from this phone."

    /** The same words as FluidMessages Web's (telegram_client.DISCLAIMER), wherever Telegram is set up. */
    const val DISCLAIMER = "Telegram isn’t an open standard: its servers and rules belong to one company and can change at any time, " +
        "so Telegram in FluidMessages may stop working until an update. Secret Chats work on the phone only."
    const val NEEDS_WEB = "Telegram through FluidMessages Web needs FluidMessages Web set up first. Or connect from this phone."
    const val PHONE_LINE = "From this phone: your chats, groups, and channels, plus Secret Chats. FluidMessages Web pauses its " +
        "Telegram so messages arrive once."
    const val WEB_LINE = "Through FluidMessages Web: your cloud chats, groups, and channels. Secret Chats need this phone."
    const val UNIFIED_PUSH = "To get Telegram messages while FluidMessages is closed without Stay connected, install a " +
        "UnifiedPush app. FluidMessages then uses it by itself. No Google services."

    /** The Notifications line on this phone's Telegram account, naming the UnifiedPush app in use ("" for none). */
    fun notifications(distributor: String, always: Boolean): String = when {
        distributor.isNotEmpty() -> "Notifications: through $distributor (UnifiedPush), also while FluidMessages is closed."
        always -> "Notifications: Stay connected keeps Telegram open in the background."
        else -> "Notifications: while FluidMessages is open. $UNIFIED_PUSH"
    }
    const val UPDATE_WEB = "Update FluidMessages Web to sign in to Telegram."
    const val API_HELP = "Every app that talks to Telegram needs an API ID and API hash. FluidMessages doesn’t have its own " +
        "yet, so Telegram may refuse to sign in. Get yours at my.telegram.org and enter them here."

    @JvmStatic
    fun secretDefault(prefs: SharedPreferences): Boolean = prefs.getBoolean(SECRET_DEFAULT, true)

    /** A typed phone number as Telegram wants it, "+" and digits (accounts.py does the same), or null if it can't be one. */
    fun phone(typed: String): String? {
        val value = typed.trim()
        if (value.isEmpty() || value.any { !it.isDigit() && it !in "+ ().-" }) return null
        val digits = value.filter(Char::isDigit)
        return if (digits.length in 6..16) "+$digits" else null
    }

    /** The code Telegram sent, without spaces or dashes, or null. */
    fun code(typed: String): String? = typed.filter { !it.isWhitespace() && it != '-' }.takeIf { it.length in 3..10 && it.all(Char::isDigit) }

    /** What's wrong with the Advanced fields, or null. Both are optional; the server checks the same way. */
    fun apiProblem(apiId: String, apiHash: String): String? = when {
        apiId.isNotBlank() && !Regex("[0-9]{1,12}").matches(apiId.trim()) -> "The API ID is a number, from my.telegram.org."
        apiHash.isNotBlank() && !Regex("[0-9a-fA-F]{32}").matches(apiHash.trim()) -> "The API hash has 32 letters and digits, from my.telegram.org."
        else -> null
    }

    /** The first sign-in step's request body. */
    fun loginRequest(phone: String, apiId: String, apiHash: String): JSONObject = JSONObject().put("phone", phone).apply {
        if (apiId.isNotBlank()) put("api_id", apiId.trim())
        if (apiHash.isNotBlank()) put("api_hash", apiHash.trim())
    }

    /** Where a step's answer leads: the next step, or done. */
    enum class Step { PHONE, CODE, PASSWORD, DONE }

    fun next(reply: JSONObject): Step = when {
        reply.has("account") -> Step.DONE
        reply.optBoolean("password") -> Step.PASSWORD
        reply.optString("login").isNotEmpty() -> Step.CODE
        else -> throw IllegalStateException("FluidMessages Web didn’t answer as expected. Try again.")
    }
}

/** The disclaimer, in a quiet card: on the guide page and on the sign-in page. */
@Composable
internal fun TelegramDisclaimer() {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large) {
        Text(TelegramSettings.DISCLAIMER, Modifier.fillMaxWidth().padding(15.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium)
    }
}

/** The Secret Chats switch, on the Telegram card in Settings → Accounts and on this phone's account page. */
@Composable
internal fun TelegramSecretSwitch(prefs: SharedPreferences) {
    var secret by remember { mutableStateOf(TelegramSettings.secretDefault(prefs)) }
    SettingsSwitch(TelegramSettings.SECRET_TITLE, TelegramSettings.SECRET_LINE, secret) {
        secret = it
        prefs.edit().putBoolean(TelegramSettings.SECRET_DEFAULT, it).apply()
    }
}

/**
 * A Telegram account: signing in step by step (phone number, the code, then the two-step password if there is one),
 * through FluidMessages Web or on this phone (TDLib, DirectTelegram.Login); or an account already signed in, which can
 * sign in again or be removed. Inline steps on one page, never pop-ups. [adding] is Add another: this phone's own
 * account isn't shown. [saved] gets FluidMessages Web's list of accounts afterwards.
 */
@Composable
internal fun TelegramAccount(prefs: SharedPreferences, existing: JSONObject?, adding: Boolean, openCompanion: Runnable, close: () -> Unit,
                             saved: (JSONArray) -> Unit) {
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val context = androidx.compose.ui.platform.LocalContext.current
    val paired = CloudBackup.paired(prefs.getString("server", "").orEmpty(), Privacy.token(prefs))
    val fields = existing?.optJSONObject("fields")
    // This phone's own Telegram, when it has one and this page is about it.
    val phoneAccount = remember { if (existing == null && !adding && DirectProtocols.on(prefs, MessageProtocol.TELEGRAM))
        DirectProtocols.account(context, MessageProtocol.TELEGRAM) else null }
    val phoneFree = !DirectProtocols.on(prefs, MessageProtocol.TELEGRAM) || phoneAccount != null
    val phoneWorks = remember { DirectTelegram.available() }
    var signingIn by remember { mutableStateOf(existing == null && phoneAccount == null) }
    var onPhone by remember { mutableStateOf(existing == null && phoneFree && phoneWorks && (phoneAccount != null || !paired)) }
    var consent by remember { mutableStateOf(DirectProtocols.on(prefs, MessageProtocol.TELEGRAM)) }
    var asking by remember { mutableStateOf(false) }
    var always by remember { mutableStateOf(DirectProtocols.stayConnected(prefs, MessageProtocol.TELEGRAM)) }
    var step by remember { mutableStateOf(TelegramSettings.Step.PHONE) }
    var phone by remember { mutableStateOf(fields?.optString("phone") ?: phoneAccount?.optString("phone").orEmpty()) }
    var advanced by remember { mutableStateOf(false) }
    var apiId by remember { mutableStateOf(fields?.optString("api_id") ?: phoneAccount?.optString("api_id").orEmpty()) }
    var apiHash by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var login by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val distributor = remember { if (phoneAccount != null) TelegramPush.distributorName(context) else "" }
    // Leaving the page part-way through drops the half-made sign-in on this phone, and its database.
    DisposableEffect(Unit) { onDispose { DirectTelegram.Login.abandon() } }

    /** This phone's sign-in finished: save the account (signing the old one out first) and connect. */
    fun savePhone(): JSONArray {
        val account = DirectTelegram.Login.finish()
        val old = DirectProtocols.account(context, MessageProtocol.TELEGRAM)
        if (old != null && old.optString("database") != account.optString("database")) DirectProtocols.removeAccount(context, MessageProtocol.TELEGRAM)
        DirectProtocols.saveAccount(context, MessageProtocol.TELEGRAM, account, always)
        SyncJob.reschedule(context)
        return if (paired) GatewayClient.accounts(prefs) ?: JSONArray() else JSONArray()
    }

    fun attempt(work: () -> TelegramSettings.Step) {
        busy = true
        error = null
        val here = onPhone
        scope.launch {
            runCatching { withContext(Dispatchers.IO) {
                val next = work()
                if (next != TelegramSettings.Step.DONE) next else if (here) savePhone() else GatewayClient.accounts(prefs) ?: JSONArray()
            } }.onSuccess { result ->
                busy = false
                when (result) {
                    is JSONArray -> saved(result)
                    is TelegramSettings.Step -> step = result
                }
            }.onFailure { error = it.message ?: if (here) "Couldn’t reach Telegram." else "Couldn’t reach FluidMessages Web."; busy = false }
        }
    }

    fun startOver() {
        DirectTelegram.Login.abandon()
        step = TelegramSettings.Step.PHONE
        code = ""
        password = ""
        login = ""
        error = null
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(when {
                existing != null -> fields?.optString("name")?.takeIf { it.isNotEmpty() } ?: existing.optString("name").ifEmpty { "Telegram" }
                phoneAccount != null && !signingIn -> phoneAccount.optString("name").ifEmpty { "Telegram" }
                else -> "Sign in to Telegram"
            }, style = MaterialTheme.typography.headlineSmall)
        }
        item { TelegramDisclaimer() }
        if (phoneAccount != null && !signingIn) {
            // This phone's own Telegram.
            item {
                Text(listOf(phoneAccount.optString("phone"), "On this phone").filter { it.isNotEmpty() }.joinToString(" · "),
                    color = scheme.onSurfaceVariant)
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Stay connected", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !always, enabled = !busy, onClick = {
                            always = false
                            prefs.edit().putBoolean(DirectProtocols.key(MessageProtocol.TELEGRAM) + ".always", false).apply()
                            DirectProtocols.restart(context)
                        }, label = { Text("While FluidMessages is open") })
                        FilterChip(selected = always, enabled = !busy, onClick = {
                            always = true
                            prefs.edit().putBoolean(DirectProtocols.key(MessageProtocol.TELEGRAM) + ".always", true).apply()
                            DirectProtocols.restart(context)
                        }, label = { Text("Stay connected") })
                    }
                    if (always) Text("Keeps a connection open in the background with an ongoing notification. This uses the most battery.",
                        color = scheme.error, fontSize = 13.sp)
                    Text(TelegramSettings.notifications(distributor, always), color = scheme.onSurfaceVariant, fontSize = 13.sp)
                }
            }
            item { TelegramSecretSwitch(prefs) }
            error?.let { item { Text(it, color = scheme.error) } }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = close) { Text("Back") }
                    Spacer(Modifier.weight(1f))
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            runCatching { withContext(Dispatchers.IO) {
                                DirectProtocols.removeAccount(context, MessageProtocol.TELEGRAM)
                                if (paired) GatewayClient.accounts(prefs) ?: JSONArray() else JSONArray()
                            } }.onSuccess { saved(it) }.onFailure { error = it.message; busy = false }
                        }
                    }) { Text(if (busy) "Signing out…" else "Sign out", color = scheme.error) }
                    AppButton(enabled = !busy, onClick = { signingIn = true; onPhone = true; startOver() }) { Text("Sign in again") }
                }
            }
            return@LazyColumn
        }
        if (!signingIn && existing != null) {
            item {
                Text(listOf(fields?.optString("phone").orEmpty(), "On FluidMessages Web").filter { it.isNotEmpty() }.joinToString(" · ") +
                    if (existing.has("error")) "\n" + existing.optString("error") else "", color = scheme.onSurfaceVariant)
            }
            error?.let { item { Text(it, color = scheme.error) } }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = close) { Text("Back") }
                    Spacer(Modifier.weight(1f))
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            runCatching { withContext(Dispatchers.IO) { GatewayClient.deleteAccount(prefs, "telegram", existing.optString("id")) } }
                                .onSuccess { saved(it ?: JSONArray()) }.onFailure { error = it.message; busy = false }
                        }
                    }) { Text("Remove", color = scheme.error) }
                    AppButton(enabled = !busy, onClick = { signingIn = true; startOver() }) { Text("Sign in again") }
                }
            }
            return@LazyColumn
        }
        // Where it connects, chosen before the first step: FluidMessages Web, or this phone (with Secret Chats).
        if (step == TelegramSettings.Step.PHONE || step == TelegramSettings.Step.DONE) item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Connect through", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !onPhone, enabled = paired && !busy && phoneAccount == null, onClick = { onPhone = false; error = null },
                        label = { Text("FluidMessages Web") })
                    FilterChip(selected = onPhone, enabled = !busy && phoneFree && phoneWorks && existing == null,
                        onClick = { error = null; if (consent) onPhone = true else asking = true }, label = { Text("This phone") })
                }
                Text(when {
                    onPhone -> TelegramSettings.PHONE_LINE
                    paired -> TelegramSettings.WEB_LINE
                    else -> TelegramSettings.NEEDS_WEB
                }, color = scheme.onSurfaceVariant, fontSize = 13.sp)
                if (!phoneWorks) Text(DirectTelegram.UNAVAILABLE, color = scheme.onSurfaceVariant, fontSize = 13.sp)
                else if (!phoneFree) Text("This phone already connects a Telegram account. More accounts go through FluidMessages Web.",
                    color = scheme.onSurfaceVariant, fontSize = 13.sp)
                if (onPhone) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !always, onClick = { always = false }, label = { Text("While FluidMessages is open") })
                        FilterChip(selected = always, onClick = { always = true }, label = { Text("Stay connected") })
                    }
                    if (always) Text("Keeps a connection open in the background with an ongoing notification. This uses the most battery.",
                        color = scheme.error, fontSize = 13.sp)
                    else Text(TelegramSettings.UNIFIED_PUSH, color = scheme.onSurfaceVariant, fontSize = 13.sp)
                }
            }
        }
        // The battery notice opens in place, under the choice, instead of in a pop-up.
        if (asking) item { BatteryConsent(MessageProtocol.TELEGRAM, { asking = false }) { consent = true; onPhone = true; asking = false } }
        if (!onPhone && !paired) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = close) { Text("Back") }
                    Spacer(Modifier.weight(1f))
                    AppButton(onClick = openCompanion::run) { Text("Set up FluidMessages Web") }
                }
            }
            return@LazyColumn
        }
        when (step) {
            TelegramSettings.Step.PHONE, TelegramSettings.Step.DONE -> {
                item {
                    OutlinedTextField(phone, { phone = it.take(24); error = null }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                        label = { Text("Phone number") }, placeholder = { Text("+1 202 555 0123") },
                        supportingText = { Text("With your country code. Telegram sends a code to your other Telegram apps, or by text.") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                }
                item {
                    TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Hide advanced" else "Advanced: your own API ID and API hash") }
                }
                if (advanced) {
                    item { Text(TelegramSettings.API_HELP, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
                    item {
                        OutlinedTextField(apiId, { apiId = it.filter(Char::isDigit).take(12); error = null }, Modifier.fillMaxWidth(), enabled = !busy,
                            singleLine = true, label = { Text("API ID (optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    item {
                        OutlinedTextField(apiHash, { apiHash = it.trim().take(32); error = null }, Modifier.fillMaxWidth(), enabled = !busy,
                            singleLine = true, label = { Text("API hash (optional)") },
                            placeholder = { Text(if (fields?.optJSONObject("api_hash")?.optBoolean("set") == true ||
                                phoneAccount?.optString("api_hash")?.isNotEmpty() == true) "Saved · leave blank to keep" else "") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    }
                }
            }
            TelegramSettings.Step.CODE -> {
                item { Text("Telegram sent a code to ${TelegramSettings.phone(phone) ?: phone}. Look in your other Telegram apps first, then your texts.",
                    style = MaterialTheme.typography.bodyLarge) }
                item {
                    OutlinedTextField(code, { code = it.take(12); error = null }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                        label = { Text("Code") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
            }
            TelegramSettings.Step.PASSWORD -> {
                item { Text("This account has a two-step password. Type it to finish signing in.", style = MaterialTheme.typography.bodyLarge) }
                item {
                    OutlinedTextField(password, { password = it; error = null }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                        label = { Text("Two-step password") }, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                }
            }
        }
        error?.let { item { Text(it, color = scheme.error) } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (step == TelegramSettings.Step.PHONE || step == TelegramSettings.Step.DONE) TextButton(onClick = {
                    if (existing != null || phoneAccount != null) signingIn = false else close()
                }) { Text("Back") }
                else TextButton(enabled = !busy, onClick = ::startOver) { Text("Start over") }
                Spacer(Modifier.weight(1f))
                AppButton(enabled = !busy, onClick = {
                    when (step) {
                        TelegramSettings.Step.PHONE, TelegramSettings.Step.DONE -> {
                            val number = TelegramSettings.phone(phone)
                            val problem = if (number == null) "Enter your phone number with its country code, like +1 202 555 0123."
                                else TelegramSettings.apiProblem(apiId, apiHash)
                            if (problem != null) { error = problem; return@AppButton }
                            // Signing in again on this phone keeps a saved API hash when the field is left blank.
                            val hash = apiHash.ifBlank { if (onPhone) phoneAccount?.optString("api_hash").orEmpty() else "" }
                            if (onPhone) attempt { DirectTelegram.Login.start(context, number!!, apiId, hash) }
                            else attempt {
                                val reply = GatewayClient.telegramStep(prefs, "login", TelegramSettings.loginRequest(number!!, apiId, apiHash))
                                login = reply.optString("login")
                                TelegramSettings.next(reply)
                            }
                        }
                        TelegramSettings.Step.CODE -> {
                            val typed = TelegramSettings.code(code) ?: run { error = "Type the code from Telegram, digits only."; return@AppButton }
                            if (onPhone) attempt { DirectTelegram.Login.code(typed) }
                            else attempt { TelegramSettings.next(GatewayClient.telegramStep(prefs, "code", JSONObject().put("login", login).put("code", typed))) }
                        }
                        TelegramSettings.Step.PASSWORD -> {
                            if (password.isEmpty()) { error = "Type your two-step password."; return@AppButton }
                            if (onPhone) attempt { DirectTelegram.Login.password(password) }
                            else attempt { TelegramSettings.next(GatewayClient.telegramStep(prefs, "password", JSONObject().put("login", login).put("password", password))) }
                        }
                    }
                }) {
                    Text(when {
                        busy -> "Waiting for Telegram…"
                        step == TelegramSettings.Step.CODE || step == TelegramSettings.Step.PASSWORD -> "Sign in"
                        else -> "Send code"
                    })
                }
            }
        }
    }
}
