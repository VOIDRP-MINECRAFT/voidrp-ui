package ru.voidrp.ui.style

/**
 * The gradients engine v2 draws on the graphics card: pairs of colours, opacity and all,
 * baked into the text shader at the pack's build.
 *
 * A gradient drawn in stripes bands on anything small — a 44-unit button in eleven stripes
 * reads as a comb — and on anything large costs dozens of shapes. On the card it is one
 * glyph along the gradient's length, its corners each given an end's colour and the card
 * blending between them, so it is smooth at any size and cheap. The price is that the pairs
 * are known in advance: the theme registers its own (the buttons, the tabs, the rail, the
 * logo) when it is built, and a gradient a page makes up on the spot is drawn in stripes as
 * before.
 */
object Gradients {

    /** How many the shader holds: five bits of a glyph's colour name one. */
    const val CAPACITY = 32

    data class Pair(val from: Paint, val to: Paint)

    @Volatile
    var table: List<Pair> = emptyList()
        private set

    /** Starts the table again, before the theme registers its own. */
    fun reset() {
        table = emptyList()
    }

    /** Registers a gradient, if there is room; the theme does this for every one it uses. */
    fun register(from: Paint, to: Paint) {
        val pair = Pair(from, to)
        if (pair in table || table.size >= CAPACITY) return
        table = table + pair
    }

    /** Where a gradient sits in the table, or null to draw it in stripes. */
    fun index(gradient: Gradient): Int? {
        val i = table.indexOf(Pair(gradient.from, gradient.to))
        return if (i >= 0) i else null
    }

    /** The table as the shader takes it: ARGB, two to a gradient, padded to [CAPACITY]. */
    fun argb(): IntArray {
        val out = IntArray(CAPACITY * 2)
        table.forEachIndexed { i, pair ->
            out[i * 2] = argb(pair.from)
            out[i * 2 + 1] = argb(pair.to)
        }
        return out
    }

    /**
     * An end as the flat pieces beside the gradient draw it: a rounded gradient's corners
     * and end bands are glyphs at one of the opacity steps, in a palette colour, so the
     * card is handed the same and the gradient runs into its own ends without a seam. An
     * end fainter than the first step is not drawn at all, and the gradient fades out to
     * nothing there rather than stopping at a tint the end next to it lacks.
     */
    private fun argb(paint: Paint): Int {
        val level = ru.voidrp.ui.pack.Glyphs.alphaLevel(paint.alpha)
        val rgb = Palette.extended(true) { Palette.nearest(paint.rgb) }
        val alpha = Math.round(level * 255.0 / ru.voidrp.ui.pack.Glyphs.ALPHA_LEVELS).toInt()
        return (alpha shl 24) or (rgb and 0xFFFFFF)
    }
}
