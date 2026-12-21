package org.fluidmessages

/**
 * The window's shape, from the space it actually has (width and height in dp), never from the kind of device: the one
 * place the phone's screens switch layout. The same names and sizes as FluidMessages Web (server/layout.js), approved
 * in mockups/adaptive.
 */
object WindowShape {
    const val VERY_SHORT = "very-short"
    const val SHORT_WIDE = "short-wide"
    const val NARROW = "narrow"
    const val MEDIUM = "medium"
    const val WIDE = "wide"
    const val VERY_WIDE = "very-wide"

    /** narrow: one pane; every other shape 600 dp or wider shows the chat list beside the chat. */
    @JvmStatic
    fun of(widthDp: Int, heightDp: Int): String = when {
        heightDp < 360 -> VERY_SHORT
        heightDp < 480 && widthDp >= 600 -> SHORT_WIDE
        widthDp < 600 || (heightDp.toFloat() / widthDp >= 1.6f && widthDp < 840) -> NARROW
        widthDp < 840 -> MEDIUM
        widthDp < 1600 -> WIDE
        else -> VERY_WIDE
    }

    /** Whether the chat list sits beside the chat. */
    @JvmStatic
    fun twoPanes(widthDp: Int, heightDp: Int): Boolean = widthDp >= 600 && of(widthDp, heightDp) != NARROW

    /** How wide the chat list is beside a chat, in dp. */
    @JvmStatic
    fun listWidth(shape: String): Int = when (shape) {
        VERY_WIDE -> 400
        WIDE -> 360
        VERY_SHORT -> 280
        else -> 300
    }

    /** The widest a column of text or settings gets before it stays centered, in dp, so lines stay readable. */
    const val READABLE = 760
}
