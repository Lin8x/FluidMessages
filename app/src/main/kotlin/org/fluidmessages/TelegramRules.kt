package org.fluidmessages

import java.util.Locale

/**
 * The phone's own Telegram connection (DirectTelegram, on TDLib): its plain rules, kept apart from TDLib so they're
 * tested on the JVM (TelegramDirectTest). TDLib itself only runs on the phone.
 *
 * A chat's target names it the same way FluidMessages Web does (TelegramClientRunner.conversation): "user:<id>" for a
 * person, "chat:<id>" for a small group, "channel:<id>" for a channel or large group. Secret Chats, which exist only on
 * this phone, are "secret:<id>" with the Secret Chat's own id. TDLib names every chat with one number; these turn one
 * into the other with TDLib's own scheme (td/telegram/DialogId.cpp).
 */
internal object TelegramRules {
    private const val ZERO_CHANNEL = -1_000_000_000_000L
    private const val ZERO_SECRET = -2_000_000_000_000L
    private val target = Regex("(user|chat|channel|secret):([1-9][0-9]{0,15})")
    private val username = Regex("@?([A-Za-z][A-Za-z0-9_]{3,31})")

    /** The placeholder pair FluidMessages ships until it registers its own (the same as server/telegram_client.py). */
    const val PLACEHOLDER_API_ID = 27140651
    const val PLACEHOLDER_API_HASH = "5f0c9b7e2d4a41a8b3e6c1d07a9f2e54"

    /** "user", "chat", "channel", or "secret", and the id, for a valid target; null otherwise. */
    fun parse(value: String): Pair<String, Long>? = target.matchEntire(value.trim())?.let { it.groupValues[1] to it.groupValues[2].toLong() }

    @JvmStatic fun valid(value: String) = parse(value) != null

    /** Secret Chats are end-to-end encrypted and live only on this phone. */
    @JvmStatic
    fun secret(target: String) = target.startsWith("secret:")

    /** A group or channel (more than two people), as opposed to a person or a Secret Chat. */
    @JvmStatic
    fun group(target: String) = target.startsWith("chat:") || target.startsWith("channel:")

    /** TDLib's chat id for a target, or 0 when it isn't one. */
    @JvmStatic
    fun chatId(target: String): Long {
        val (kind, id) = parse(target) ?: return 0
        return when (kind) {
            "user" -> id
            "chat" -> -id
            "channel" -> ZERO_CHANNEL - id
            else -> ZERO_SECRET + id
        }
    }

    @JvmStatic fun user(id: Long) = "user:$id"
    @JvmStatic fun basicGroup(id: Long) = "chat:$id"
    @JvmStatic fun supergroup(id: Long) = "channel:$id"
    @JvmStatic fun secretChat(id: Int) = "secret:$id"

    /** A message's id in FluidMessages' store: the same chat and message always give the same id. */
    @JvmStatic
    fun recordId(target: String, messageId: Long) = "telegram-" + target.replace(':', '-') + "-" + messageId

    /** What someone typed to start a chat: a @username, or a phone number with its country code, as TDLib wants it. */
    data class Typed(val username: String?, val phone: String?)

    @JvmStatic
    fun typed(value: String): Typed? {
        val text = value.trim()
        username.matchEntire(text)?.let { return Typed(it.groupValues[1], null) }
        return TelegramSettings.phone(text)?.let { Typed(null, it) }
    }

    /**
     * Whether a new one-to-one chat started from FluidMessages becomes a Secret Chat: the "Start new chats as Secret
     * Chats" switch, on by default. Groups and channels can't be secret on Telegram.
     */
    @JvmStatic
    fun startSecret(switchOn: Boolean, group: Boolean) = switchOn && !group

    /** A Secret Chat's name in the inbox: a lock before the person's name, so it never looks like their usual chat. */
    @JvmStatic
    fun secretTitle(name: String) = "🔒 " + name.ifBlank { "Secret Chat" }

    const val SECRET_NOTICE = "Secret Chat · end-to-end encrypted. Its messages are only on this phone: not on Telegram’s " +
        "servers, not on FluidMessages Web, and not in backups."
    const val SECRET_WAITING = "Waiting for them to open the Secret Chat on their phone. Messages go once they do."
    const val SECRET_CLOSED = "This Secret Chat was closed. Start a new one to keep talking end to end."

    /**
     * Whether a stored message may leave this phone (FluidMessages Web, backups, sync). Secret Chat messages never do:
     * Telegram keeps them on one device on purpose, and so does FluidMessages.
     */
    @JvmStatic
    fun leavesPhone(secret: Boolean) = !secret

    /** Telegram's server words for an error, in plain words (the same as server/telegram_client.plain_error). */
    @JvmStatic
    fun plainError(code: Int, message: String?): String {
        val text = message.orEmpty().uppercase(Locale.ROOT)
        val wait = Regex("(?:FLOOD_WAIT_|RETRY AFTER )([0-9]+)").find(text)?.groupValues?.get(1)?.toLongOrNull()
        return when {
            "API_ID" in text -> "Telegram didn’t accept this app’s API ID. FluidMessages doesn’t have its own yet: get yours at " +
                "my.telegram.org (API development tools) and enter it under Advanced."
            "PHONE_NUMBER_INVALID" in text || "PHONE_NUMBER_BANNED" in text -> "That phone number isn’t right. Include your country code, like +1 202 555 0123."
            "PHONE_CODE_INVALID" in text || "PHONE_CODE_EMPTY" in text -> "That code isn’t right. Check the newest message from Telegram."
            "PHONE_CODE_EXPIRED" in text -> "That code expired. Start again to get a new one."
            "PASSWORD_HASH_INVALID" in text -> "That two-step password isn’t right."
            wait != null || code == 429 -> "Telegram asks to wait ${maxOf(1, ((wait ?: 60) + 59) / 60)} minutes before trying again."
            "USERNAME_NOT_OCCUPIED" in text || "USERNAME_INVALID" in text -> "No one on Telegram has that username."
            "USER_PRIVACY_RESTRICTED" in text -> "Their Telegram privacy settings don’t allow this."
            else -> "Telegram couldn’t be reached or refused the sign-in. Try again in a little while."
        }
    }

    /** Words for a message without text: "Photo", "Voice message", and the like, with the caption when there is one. */
    @JvmStatic
    fun describe(kind: String, caption: String?): String {
        val label = when (kind) {
            "photo" -> "Photo"
            "video" -> "Video"
            "animation" -> "GIF"
            "voice" -> "Voice message"
            "audio" -> "Audio"
            "document" -> "File"
            "sticker" -> "Sticker"
            "location" -> "Location"
            "contact" -> "Contact"
            "poll" -> "Poll"
            "call" -> "Call"
            else -> "A message FluidMessages can’t show yet. Open Telegram to see it."
        }
        val text = caption.orEmpty().trim()
        return if (text.isEmpty()) label else if (kind == "sticker") "$label $text" else text
    }

    /**
     * The UnifiedPush app to use for Telegram's notifications: the one picked before while it's still installed, else
     * the first one installed. Null when there's none, and then Stay connected keeps messages coming.
     */
    @JvmStatic
    fun distributor(saved: String?, installed: List<String>): String? =
        if (!saved.isNullOrEmpty() && saved in installed) saved else installed.firstOrNull()
}
