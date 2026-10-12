package ru.voidrp.ui.pack

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/**
 * Engine v2: every glyph of ours carries a signature in its own picture, so the text shader
 * knows it by what it is rather than by its colour.
 *
 * The first engine marked a glyph by the high nibble of its red, and eight of the sixteen
 * nibbles were markers: another plugin's chat line in `#B22222` or `#3498DB` was taken for a
 * piece of a page and flung across the screen. A signature cannot be met by accident, and the
 * whole colour is left for data.
 *
 * ### The signature
 *
 * The four corner texels of the glyph's cell hold the colour `56 GG BB` at **alpha 0**: 0x56
 * is the mark, GG says how the colour is to be read ([LAYOUT_STANDARD], [LAYOUT_MOTION]) and
 * BB how the frame is taken off. A glyph in the atlas is its whole cell (the client measures
 * the ink only for the advance), so the corners are the cell's; and alpha 0 is what keeps
 * them out of that measurement — the client takes any texel with alpha for ink, and one at
 * the right edge of the cell would have widened every glyph. The atlas keeps the colour of
 * a transparent texel as it is, and the fragment shader never draws one.
 *
 * ### Taking the frame off
 *
 * A glyph's four corners run through the vertex shader one at a time. Each finds its own
 * corner texel among the four around the atlas point it sits on — the atlas keeps a clear
 * texel between glyphs, so only one of the four is signed, and which one says which way is
 * inward — and must then step off it without seeing the others:
 *
 *  - **Rows** (BB = units × 8): a row is added above and below every cell, the signature in
 *    their end texels. The font is told [height] + 2u and [ascent] + u, so the glyph's own
 *    rows land exactly where they were; the shader moves each corner u units back inward and
 *    its texture coordinate one texel. Nothing is resampled — text, corners and icons stay
 *    pixel for pixel what they were. Used whenever a texel is a whole number of units.
 *  - **Stretch** (BB = 0): the picture's own corner texels are overwritten, and the shader
 *    steps the texture coordinate one texel inward on both axes, stretching the inside over
 *    the glyph. For pictures drawn at a fractional scale — a server's own images — where a
 *    one-texel ring is nothing.
 *
 * Only the beta pack is signed; see [PackBuilder].
 */
object Signature {

    const val MARK = 0x56
    const val LAYOUT_STANDARD = 0x52
    /** The colour is a pointer's place and speed ([ru.voidrp.ui.input.MotionCodec]). */
    const val LAYOUT_MOTION = 0x53

    /**
     * A gradient glyph: the colour is y + 64 (11 bits), a gradient (5) and how far to trim
     * the far end (8), in units — or, for the 1024-long ones, in twos.
     */
    const val LAYOUT_GRADIENT_V = 0x54
    const val LAYOUT_GRADIENT_H = 0x55
    const val LAYOUT_GRADIENT_V2 = 0x56
    const val LAYOUT_GRADIENT_H2 = 0x57

    /**
     * A letter of a text sheet: read like [LAYOUT_STANDARD], and drawn texel for pixel where
     * the window allows (see the shader's `voidrp_snap`).
     */
    const val LAYOUT_TEXT = 0x58

    /** A page of the client's font atlas: no glyph's picture can be larger. */
    private const val ATLAS = 256

    /** The largest step a rows frame can say, in eighths of a unit. */
    private const val MAX_TRIM_EIGHTHS = 255

    /** What a signing did, for the log and the tests. */
    data class Report(val rows: Int, val stretched: Int, val unsigned: List<String>)

    /**
     * Signs every bitmap glyph of the `voidrp` fonts in [entries] — paths to contents, in the
     * order they go into the archive — and returns the new set. Pictures that no font uses any
     * more after it are left out. Fonts that point at the client's own textures (item icons)
     * are left as they are: they are known by a checksum instead.
     */
    fun sign(entries: Map<String, ByteArray>, layoutOf: (String) -> Int = { LAYOUT_STANDARD }): Pair<LinkedHashMap<String, ByteArray>, Report> {
        val out = LinkedHashMap(entries)
        val signedTextures = mutableMapOf<String, String>()
        val used = mutableSetOf<String>()
        val replaced = mutableSetOf<String>()
        var rows = 0
        var stretched = 0
        val unsigned = mutableListOf<String>()

        for ((path, bytes) in entries) {
            if (!path.startsWith("assets/voidrp/font/") || !path.endsWith(".json")) continue
            val font = JsonParser.parseString(String(bytes, Charsets.UTF_8)).asJsonObject
            val providers = font.getAsJsonArray("providers") ?: continue
            var changed = false
            for (element in providers) {
                val provider = element.asJsonObject
                if (provider.get("type")?.asString != "bitmap") continue
                val file = provider.get("file")?.asString ?: continue
                if (!file.startsWith("voidrp:")) continue
                val texture = "assets/voidrp/textures/" + file.removePrefix("voidrp:")
                val source = entries[texture]
                if (source == null) {
                    unsigned += "$path → $file (no such picture)"
                    continue
                }
                val height = provider.get("height")?.asInt ?: 8
                val ascent = provider.get("ascent")?.asInt ?: 7
                val chars = provider.getAsJsonArray("chars")
                val key = "$texture@$height"
                val name = signedTextures.getOrPut(key) {
                    val signed = signTexture(source, chars, height, layoutOf(file))
                    if (signed == null) {
                        unsigned += "$path → $file"
                        ""
                    } else {
                        val newPath = "v2/" + file.removePrefix("voidrp:").removeSuffix(".png").replace('/', '_') + "_h$height.png"
                        out["assets/voidrp/textures/$newPath"] = signed.png
                        if (signed.rowsUnits > 0) rows++ else stretched++
                        newPath + "|" + signed.rowsUnits
                    }
                }
                if (name.isEmpty()) {
                    used += texture
                    continue
                }
                val (newPath, units) = name.split('|').let { it[0] to it[1].toInt() }
                provider.addProperty("file", "voidrp:$newPath")
                if (units > 0) {
                    provider.addProperty("height", height + 2 * units)
                    provider.addProperty("ascent", ascent + units)
                }
                replaced += texture
                changed = true
            }
            if (changed) out[path] = font.toString().toByteArray(Charsets.UTF_8)
        }
        // Originals nobody points at any more.
        (replaced - used).forEach { out.remove(it) }
        return out to Report(rows, stretched, unsigned)
    }

    private class Signed(val png: ByteArray, val rowsUnits: Int)

    private fun signTexture(bytes: ByteArray, chars: JsonArray?, height: Int, layout: Int): Signed? {
        val image = ImageIO.read(ByteArrayInputStream(bytes)) ?: return null
        val rows = chars?.size() ?: return null
        if (rows == 0) return null
        val columns = chars[0].asString.codePointCount(0, chars[0].asString.length)
        if (columns == 0 || image.width % columns != 0 || image.height % rows != 0) return null
        val cellWidth = image.width / columns
        val cellHeight = image.height / rows

        // Rows, when a texel is a whole number of units — repeating each row of the picture
        // as often as it takes to bring the step under what one byte can say.
        if (height % cellHeight == 0) {
            var units = height / cellHeight
            var repeat = 1
            while (units * 8 > MAX_TRIM_EIGHTHS && units % 2 == 0) {
                units /= 2
                repeat *= 2
            }
            // A glyph's picture must fit a page of the font atlas, rows added and all — one
            // that does not is dropped by the client, which draws its missing-glyph box at a
            // width of its own and moves everything after it.
            val fits = cellWidth * repeat <= ATLAS && cellHeight * repeat + 2 <= ATLAS
            if (units in 1..(MAX_TRIM_EIGHTHS / 8) && fits) {
                return Signed(rowsFrame(image, rows, columns, cellWidth, cellHeight, repeat, layout, units * 8), units)
            }
        }
        if (cellWidth < 3 || cellHeight < 3) return null
        return Signed(stretchFrame(image, rows, columns, cellWidth, cellHeight, layout), 0)
    }

    private fun signatureArgb(layout: Int, trimEighths: Int): Int =
        (MARK shl 16) or (layout shl 8) or trimEighths

    /** How far in from a cell's left edge its ink ends — what the client takes for its width. */
    private fun inkWidth(image: BufferedImage, x0: Int, y0: Int, width: Int, height: Int): Int {
        for (x in width - 1 downTo 0) {
            for (y in 0 until height) if (image.getRGB(x0 + x, y0 + y) ushr 24 != 0) return x + 1
        }
        return 0
    }

    private fun rowsFrame(
        image: BufferedImage, rows: Int, columns: Int, cellWidth: Int, cellHeight: Int,
        repeat: Int, layout: Int, trimEighths: Int,
    ): ByteArray {
        // Repeated both ways: the client scales a glyph by one factor for both axes.
        val tall = cellHeight * repeat + 2
        val wide = cellWidth * repeat
        val out = BufferedImage(columns * wide, rows * tall, BufferedImage.TYPE_INT_ARGB)
        val signature = signatureArgb(layout, trimEighths)
        for (row in 0 until rows) for (column in 0 until columns) {
            val x0 = column * cellWidth
            val y0 = row * cellHeight
            val left = column * wide
            val top = row * tall
            for (y in 0 until cellHeight * repeat) for (x in 0 until wide) {
                out.setRGB(left + x, top + 1 + y, image.getRGB(x0 + x / repeat, y0 + y / repeat))
            }
            for (y in intArrayOf(top, top + tall - 1)) {
                out.setRGB(left, y, signature)
                out.setRGB(left + wide - 1, y, signature)
            }
        }
        return png(out)
    }

    private fun stretchFrame(
        image: BufferedImage, rows: Int, columns: Int, cellWidth: Int, cellHeight: Int, layout: Int,
    ): ByteArray {
        val out = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until image.height) for (x in 0 until image.width) out.setRGB(x, y, image.getRGB(x, y))
        val signature = signatureArgb(layout, 0)
        for (row in 0 until rows) for (column in 0 until columns) {
            val x0 = column * cellWidth
            val y0 = row * cellHeight
            for (y in intArrayOf(y0, y0 + cellHeight - 1)) {
                out.setRGB(x0, y, signature)
                out.setRGB(x0 + cellWidth - 1, y, signature)
            }
        }
        return png(out)
    }

    private fun png(image: BufferedImage): ByteArray =
        ByteArrayOutputStream().also { ImageIO.write(image, "PNG", it) }.toByteArray()

    /**
     * The checksum an item icon carries in place of a signature: the client's own textures
     * cannot be signed, so these glyphs say who they are with 13 bits worked out from their
     * own 11 bits of height. The same arithmetic is in the shader (`voidrp_icon_check`).
     */
    fun iconCheck(y11: Int): Int {
        val h = ((y11.toLong() and 0x7FF) * 2654435761L + 0x9E37L) and 0xFFFFFFFFL
        return (((h ushr 16) xor ICON_SALT.toLong()) and 0x1FFF).toInt()
    }

    /**
     * Mixed into the check so that no colour the game or a plugin is likely to write passes
     * it. Without it black — all zeros — checked out as an icon at height zero: the black
     * outline of the experience level was carried off and drawn white in the middle of the
     * screen. Chosen so that none of the colours `SignatureTest` lists passes.
     */
    const val ICON_SALT = 0x1000
}
