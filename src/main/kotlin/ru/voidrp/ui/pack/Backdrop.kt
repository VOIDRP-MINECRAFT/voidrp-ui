package ru.voidrp.ui.pack

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import ru.voidrp.ui.style.Theme

/**
 * The ground a page stands on, as the site's premium GUI paints it: a dark vertical wash,
 * three soft pools of light (violet above left, fuchsia above right, green below) and a fine
 * grid that fades out towards the edges.
 *
 * None of it can be built from shapes: the pools are radial gradients and the grid is a
 * whisper of a line, fainter than the faintest opacity step. So both are baked into the pack
 * from the theme's colours:
 *
 *  - **The light** is one picture of a 2048 × 1024 canvas, in two halves of 256 × 256 texels
 *    each drawn 1024 units square. Four units to a texel is invisible on gradients this soft,
 *    and an ordered dither keeps the steps from showing as bands. It is laid out for a 16:9
 *    screen and centred; a wider one gets the ground colour past its ends.
 *  - **The grid** is a tile of 256 × 254 units with a one-unit line every 32, at every opacity
 *    step, laid only inside the ellipse the site masks it with.
 */
object Backdrop {

    /** The two halves of the light, in their own font. */
    const val FONT = "ui_backdrop"
    const val LEFT = ''
    const val RIGHT = ''

    /** The light's halves are drawn this many units square. */
    const val HALF = 1024

    /** Texels to a side of each half. */
    private const val TEXELS = 256

    /** The grid tile, one per opacity step in the shape fonts. */
    const val GRID = ''
    const val GRID_WIDTH = 256
    const val GRID_HEIGHT = 254
    const val GRID_STEP = 32

    /** How strong a grid line is at the full opacity step: the site's is 0.028–0.035. */
    private const val GRID_STRENGTH = 0.3

    /** The reference screen the light is laid out for: 16:9 of the 1024-unit canvas. */
    private const val REFERENCE_WIDTH = 1820

    /** The light's two halves, from the theme as it is now. */
    fun halves(): Pair<ByteArray, ByteArray> {
        val full = BufferedImage(TEXELS * 2, TEXELS, BufferedImage.TYPE_INT_ARGB)
        val top = mix(Theme.BG, Theme.SURFACE, 0.10)
        val middle = mix(Theme.BG, Theme.SURFACE, 0.32)
        val bottom = mix(Theme.BG, Theme.SURFACE, 0.06)
        // Where the reference screen sits on the 2048-unit canvas.
        val left = (HALF * 2 - REFERENCE_WIDTH) / 2.0
        data class Pool(val cx: Double, val cy: Double, val rx: Double, val ry: Double, val rgb: Int, val alpha: Double, val reach: Double)
        val pools = listOf(
            // A touch stronger than the site's: over a game the eye sits further back.
            Pool(left + REFERENCE_WIDTH * 0.18, -0.08 * 1024, 760.0, 520.0, Theme.VIOLET, 0.30, 0.62),
            Pool(left + REFERENCE_WIDTH * 1.04, 0.04 * 1024, 680.0, 460.0, Theme.FUCHSIA, 0.18, 0.60),
            Pool(left + REFERENCE_WIDTH * 0.50, 1.22 * 1024, 940.0, 640.0, Theme.GREEN, 0.11, 0.62),
        )
        val bayer = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)
        for (ty in 0 until TEXELS) for (tx in 0 until TEXELS * 2) {
            val x = (tx + 0.5) * HALF / TEXELS
            val y = (ty + 0.5) * HALF / TEXELS
            val t = y / 1024.0
            var r: Double
            var g: Double
            var b: Double
            run {
                val base = if (t < 0.44) mix(top, middle, t / 0.44) else mix(middle, bottom, (t - 0.44) / 0.56)
                r = (base shr 16 and 0xFF).toDouble(); g = (base shr 8 and 0xFF).toDouble(); b = (base and 0xFF).toDouble()
            }
            for (pool in pools) {
                // CSS `radial-gradient(rx ry at cx cy, colour, transparent reach)`.
                val d = Math.sqrt(((x - pool.cx) / pool.rx).let { it * it } + ((y - pool.cy) / pool.ry).let { it * it })
                val a = pool.alpha * (1.0 - smooth((d / pool.reach).coerceIn(0.0, 1.0)))
                if (a <= 0) continue
                r += ((pool.rgb shr 16 and 0xFF) - r) * a
                g += ((pool.rgb shr 8 and 0xFF) - g) * a
                b += ((pool.rgb and 0xFF) - b) * a
            }
            val dither = (bayer[(ty and 3) * 4 + (tx and 3)] / 16.0) - 0.5
            fun channel(v: Double) = Math.round(v + dither).toInt().coerceIn(0, 255)
            full.setRGB(tx, ty, (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b))
        }
        return png(full.getSubimage(0, 0, TEXELS, TEXELS)) to png(full.getSubimage(TEXELS, 0, TEXELS, TEXELS))
    }

    /** The colour past the ends of the light, on a screen wider than it. */
    val ground: Int get() = mix(Theme.BG, Theme.SURFACE, 0.12)

    /** The grid tile at one opacity step. */
    fun gridTile(level: Int): ByteArray {
        val image = BufferedImage(GRID_WIDTH, GRID_HEIGHT, BufferedImage.TYPE_INT_ARGB)
        val alpha = Math.round(level.toDouble() / Glyphs.ALPHA_LEVELS * GRID_STRENGTH * 255).toInt().coerceIn(1, 255)
        val line = (alpha shl 24) or (Theme.LINE and 0xFFFFFF)
        // Lines away from the tile's edges, so stepping over a frame never cuts one; the last
        // column carries one too, so the tile is as wide as it is drawn.
        for (y in 0 until GRID_HEIGHT) for (x in 0 until GRID_WIDTH) {
            if ((x + GRID_STEP / 2) % GRID_STEP == 0 || (y + GRID_STEP / 2) % GRID_STEP == 0) image.setRGB(x, y, line)
        }
        for (y in 0 until GRID_HEIGHT) if (image.getRGB(GRID_WIDTH - 1, y) ushr 24 == 0) image.setRGB(GRID_WIDTH - 1, y, (1 shl 24))
        return png(image)
    }

    /** How far the pen moves past a grid tile: its whole width, plus the client's one. */
    const val GRID_ADVANCE = GRID_WIDTH + 1

    /** How far the pen moves past a half of the light. */
    const val HALF_ADVANCE = HALF + 1

    /** The font of the light: its two halves, and the spacers every font of ours carries. */
    fun fontJson(): String {
        val advances = Glyphs.spacers().entries.joinToString(", ") { (char, advance) ->
            "\"${Fonts.escapeJson(char)}\": $advance"
        }
        return Fonts.compact(
            """{"providers": [{"type": "space", "advances": { $advances }},
            {"type": "bitmap", "file": "voidrp:backdrop/light_left.png", "ascent": 0, "height": $HALF, "chars": ["${Fonts.escapeJson(LEFT.toString())}"]},
            {"type": "bitmap", "file": "voidrp:backdrop/light_right.png", "ascent": 0, "height": $HALF, "chars": ["${Fonts.escapeJson(RIGHT.toString())}"]}]}"""
        )
    }

    private fun smooth(t: Double): Double = t * t * (3 - 2 * t)

    private fun mix(a: Int, b: Int, t: Double): Int {
        val k = t.coerceIn(0.0, 1.0)
        fun ch(shift: Int) = Math.round((a shr shift and 0xFF) + ((b shr shift and 0xFF) - (a shr shift and 0xFF)) * k).toInt()
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun png(image: BufferedImage): ByteArray =
        ByteArrayOutputStream().also { ImageIO.write(image, "PNG", it) }.toByteArray()
}
