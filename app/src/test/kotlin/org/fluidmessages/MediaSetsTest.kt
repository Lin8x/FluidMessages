package org.fluidmessages

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaSetsTest {
    // Lines whose id starts with "pic" stand in for photos and videos (Android's Uri isn't available in unit tests).
    private val picture = { line: ChatLine -> line.id.startsWith("pic") }
    private fun line(id: String, time: String, outgoing: Boolean = true, text: String = "", at: Long = 0L, author: String? = null,
                     status: String = "") = ChatLine(id, text, "", outgoing, status, time, author, at = at)

    @Test fun samePersonSameMinuteMakesOneSet() {
        val lines = listOf(line("hello", "9:40 AM", text = "Hi"), line("pic1", "9:41 AM", text = "From the lake"),
            line("pic2", "9:41 AM"), line("pic3", "9:41 AM"), line("pic4", "9:42 AM"), line("pic5", "9:42 AM"))
        assertEquals(mapOf(1 to listOf(1, 2, 3), 4 to listOf(4, 5)), mediaSets(lines, picture))
    }

    @Test fun storedTimesGroupByTheMinute() {
        val lines = listOf(line("pic1", "9:41 AM", at = 60_000L * 100 + 5_000), line("pic2", "9:41 AM", at = 60_000L * 100 + 59_000),
            line("pic3", "9:42 AM", at = 60_000L * 101 + 1_000))
        assertEquals(mapOf(0 to listOf(0, 1)), mediaSets(lines, picture))
    }

    @Test fun differentSendersWordsAndSinglesStayApart() {
        val lines = listOf(line("pic1", "9:41 AM"), line("pic2", "9:41 AM", outgoing = false, author = "Rin"),
            line("pic3", "9:41 AM", outgoing = false, author = "Rin"), line("pic4", "9:41 AM", outgoing = false, author = "Rin", text = "And this one"),
            line("pic5", "9:41 AM", outgoing = false, author = "Ada"))
        assertEquals(mapOf(1 to listOf(1, 2)), mediaSets(lines, picture))
    }

    @Test fun setStatusCountsWhatIsStillSending() {
        val lines = listOf(line("pic1", "9:41 AM"), line("pic2", "9:41 AM", status = "Sending…"), line("pic3", "9:41 AM", status = "Sending…"))
        assertEquals("Sending 2 of 3…", setStatus(lines))
        assertEquals("Sent", setStatus(lines.map { it.copy(status = "") }))
        assertEquals("Received", statusWords(line("pic9", "9:41 AM", outgoing = false)))
    }
}

class MediaLabelTest {
    private fun photo(name: String, text: String = "Photo", kind: AttachmentKind = AttachmentKind.PHOTO) = ChatLine("pic", text, "Dec 6", true, "",
        "9:41 AM", attachment = Attachment(kind, null, name, if (kind == AttachmentKind.VIDEO) "video/mp4" else "image/jpeg"))

    @Test fun repliesAndForwardsNameTheKindTimeAndFile() {
        assertEquals("Photo · Dec 6, 9:41 AM · IMG_2041.jpg", photo("IMG_2041.jpg").quoteText())
        assertEquals("Video · Dec 6, 9:41 AM · clip.mp4: At the lake", photo("clip.mp4", "At the lake", AttachmentKind.VIDEO).quoteText())
        // A picture with no file name of its own still says what and when.
        assertEquals("Photo · Dec 6, 9:41 AM", photo("Photo").quoteText())
        assertEquals("Just words", ChatLine("t", "Just words", "", true, "", "9:41 AM").quoteText())
        assertEquals("Forwarded “Photo · Dec 6, 9:41 AM · IMG_2041.jpg” by “Me”", forwardAsSms(photo("IMG_2041.jpg").quoteText(), "Me"))
    }

    @Test fun aSetIsNamedByCountKindAndTime() {
        val lines = listOf(photo("a.jpg", "From the lake"), photo("b.jpg"), photo("c.mp4", kind = AttachmentKind.VIDEO))
        assertEquals("3 photos and videos · Dec 6, 9:41 AM: From the lake", setLabel(lines))
        assertEquals("2 photos · Dec 6, 9:41 AM", setLabel(listOf(photo("a.jpg"), photo("b.jpg"))))
        assertEquals("pic", setReplyTarget(lines).id)
        assertEquals(setLabel(lines), setReplyTarget(lines).quoteText())
    }
}
