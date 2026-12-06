package org.fluidmessages

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.CallLog
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * What a sync sends FluidMessages Web besides texts (server/phone_sync.py): which picture messages carry a photo or
 * video (and the files themselves, once each), the Phone tab's Recents, and contact photos for the people in them.
 */
object CompanionSync {
    /** A picture message's photo or file, described like an attachment, or null when it has none on this phone. */
    @JvmStatic
    fun attachment(context: Context, item: JSONObject): JSONObject? {
        val id = item.optString("id")
        val store = ProtocolStore.get(context)
        return try {
            val file = item.optJSONObject("attachment")
            if (file != null) {
                val saved = store.attachmentFile(id)
                if (!saved.isFile) return null
                JSONObject().put("name", file.optString("name").take(200)).put("mime", file.optString("mime").lowercase())
                    .put("size", saved.length()).put("kind", file.optString("kind", "file"))
            } else if (item.optBoolean("photo")) {
                val saved = store.photoFile(id)
                if (!saved.isFile) return null
                JSONObject().put("name", "").put("mime", pictureType(saved)).put("size", saved.length()).put("kind", "photo")
            } else null
        } catch (error: Exception) { null }
    }

    /** The file behind [attachment], to upload. */
    @JvmStatic
    fun file(context: Context, item: JSONObject): File? = try {
        val store = ProtocolStore.get(context)
        val id = item.optString("id")
        (if (item.optJSONObject("attachment") != null) store.attachmentFile(id) else store.photoFile(id)).takeIf { it.isFile }
    } catch (error: Exception) { null }

    /** Photos are kept as .jpg whatever they are; the first bytes say what they really are. */
    private fun pictureType(file: File): String {
        val head = ByteArray(12)
        val read = file.inputStream().use { it.read(head) }
        if (read < 4) return "image/jpeg"
        return when {
            head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte() -> "image/png"
            head[0] == 'G'.code.toByte() && head[1] == 'I'.code.toByte() && head[2] == 'F'.code.toByte() -> "image/gif"
            read >= 12 && String(head, 8, 4, Charsets.US_ASCII) == "WEBP" -> "image/webp"
            read >= 12 && String(head, 4, 4, Charsets.US_ASCII) == "ftyp" -> "image/heic"
            else -> "image/jpeg"
        }
    }

    /** The Phone tab's Recents, without calls in hidden chats. Names come from contacts, as on the phone. */
    @JvmStatic
    fun calls(context: Context, prefs: SharedPreferences): JSONArray {
        val result = JSONArray()
        if (Privacy.decoyMode(prefs)) return result
        for (call in readCalls(context, prefs.getBoolean("showPhoneCalls", true))) {
            if (result.length() >= 300) break
            val protocol = if (call.protocol == "Phone") MessageProtocol.SMS else MessageProtocol.parse(call.protocol.lowercase())
            if (HiddenChats.addressHidden(prefs, call.address) || Privacy.hidden(prefs, call.address, protocol)) continue
            result.put(JSONObject().put("name", call.name.take(200)).put("address", call.address.take(200)).put("protocol", call.protocol.take(40))
                .put("type", kind(call.type)).put("date", call.date).put("seconds", call.seconds).put("video", call.video))
        }
        return result
    }

    /** Android's call types, kept as they are: 1 incoming, 2 outgoing, 3 missed, 5 declined, 6 blocked. */
    private fun kind(type: Int) = if (type in listOf(CallLog.Calls.INCOMING_TYPE, CallLog.Calls.OUTGOING_TYPE, CallLog.Calls.MISSED_TYPE,
            CallLog.Calls.VOICEMAIL_TYPE, CallLog.Calls.REJECTED_TYPE, CallLog.Calls.BLOCKED_TYPE, CallLog.Calls.ANSWERED_EXTERNALLY_TYPE)) type else 0

    /**
     * Contact photos for these numbers, 96 pixels square, as [{name, numbers, photo}], at most 300 people. Several
     * numbers of one contact share one entry.
     */
    @JvmStatic
    fun avatars(context: Context, prefs: SharedPreferences, numbers: Collection<String>): JSONArray {
        val result = JSONArray()
        val contacts = ContactDirectory.shared(context)
        if (!contacts.allowed() || Privacy.decoyMode(prefs)) return result
        val people = LinkedHashMap<String, Pair<ContactDirectory.Match, MutableList<String>>>()
        for (number in numbers) {
            if (!SmsStore.validRecipient(number) || HiddenChats.addressHidden(prefs, number)) continue
            val match = contacts.find(number) ?: continue
            if (match.photo() == null) continue
            people.getOrPut(match.uri()?.toString() ?: match.name()) { match to mutableListOf() }.second += number
        }
        for ((match, list) in people.values) {
            if (result.length() >= 300) break
            val photo = small(context, match) ?: continue
            result.put(JSONObject().put("name", match.name().take(200)).put("numbers", JSONArray(list.take(20))).put("photo", photo))
        }
        return result
    }

    private fun small(context: Context, match: ContactDirectory.Match): String? = try {
        val bitmap = context.contentResolver.openInputStream(match.photo()!!)?.use { BitmapFactory.decodeStream(it) } ?: return null
        val side = minOf(bitmap.width, bitmap.height)
        val square = Bitmap.createBitmap(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side)
        val scaled = Bitmap.createScaledBitmap(square, 96, 96, true)
        val bytes = ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        Base64.encodeToString(bytes, Base64.NO_WRAP).takeIf { it.length <= 48_000 }
    } catch (error: Exception) { null }

    /** A short fingerprint, so contact photos are only sent again when one changed. */
    @JvmStatic
    fun fingerprint(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
}
