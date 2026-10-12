package ru.voidrp.ui

import com.google.gson.JsonParser
import java.io.File
import java.util.zip.ZipFile
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import ru.voidrp.ui.pack.PackBuilder
import ru.voidrp.ui.pack.Signature

/** Engine v2: every glyph of ours in the beta pack carries its signature, and nothing else moves. */
class SignatureTest {

    private fun build(beta: Boolean): Map<String, ByteArray> {
        val target = File.createTempFile("voidrp-sig", ".zip").apply { deleteOnExit() }
        PackBuilder(beta = beta).build(target)
        return ZipFile(target).use { zip -> zip.entries().toList().associate { it.name to zip.getInputStream(it).readBytes() } }
    }

    /** [advance] is what the client moves the pen by: `(int)(0.5 + ink × height / cell height) + 1`. */
    private data class Cell(val font: String, val char: Int, val advance: Int, val height: Int, val ascent: Int)

    /** Every glyph's ink width and the font's height and ascent, as the client reads them. */
    private fun cells(pack: Map<String, ByteArray>, rowsAdded: Boolean): Map<Pair<String, Int>, Cell> {
        val out = mutableMapOf<Pair<String, Int>, Cell>()
        for ((path, bytes) in pack) {
            if (!path.startsWith("assets/voidrp/font/")) continue
            val font = JsonParser.parseString(String(bytes)).asJsonObject
            for (element in font.getAsJsonArray("providers")) {
                val provider = element.asJsonObject
                if (provider.get("type").asString != "bitmap") continue
                val file = provider.get("file").asString
                if (!file.startsWith("voidrp:")) continue
                val image = ImageIO.read(pack.getValue("assets/voidrp/textures/" + file.removePrefix("voidrp:")).inputStream())
                val chars = provider.getAsJsonArray("chars").map { it.asString.codePoints().toArray() }
                val cellW = image.width / chars[0].size
                val cellH = image.height / chars.size
                chars.forEachIndexed { row, codes ->
                    codes.forEachIndexed { column, code ->
                        var ink = 0
                        for (x in cellW - 1 downTo 0) {
                            if ((0 until cellH).any { y -> image.getRGB(column * cellW + x, row * cellH + y) ushr 24 != 0 }) {
                                ink = x + 1
                                break
                            }
                        }
                        val height = provider.get("height").asInt
                        val advance = (0.5 + ink * height.toDouble() / cellH).toInt() + 1
                        out[path to code] = Cell(path, code, advance, height, provider.get("ascent").asInt)
                    }
                }
            }
        }
        return out
    }

    @Test
    fun `the beta pack signs every glyph of ours and keeps every width`() {
        val plain = build(beta = false)
        val beta = build(beta = true)
        val before = cells(plain, rowsAdded = false)
        val after = cells(beta, rowsAdded = true)
        var checked = 0
        for ((key, cell) in before) {
            val signed = after[key] ?: continue
            // The client advances a glyph by its ink: that must not change, or pages drift.
            assertEquals(cell.advance, signed.advance, "advance of ${key.first} U+${Integer.toHexString(key.second)}")
            checked++
        }
        assertTrue(checked > 1000, "checked $checked glyphs")

        // And every picture a voidrp font points at is signed at its corners.
        for ((path, bytes) in beta) {
            if (!path.startsWith("assets/voidrp/font/")) continue
            val font = JsonParser.parseString(String(bytes)).asJsonObject
            for (element in font.getAsJsonArray("providers")) {
                val provider = element.asJsonObject
                if (provider.get("type").asString != "bitmap") continue
                val file = provider.get("file").asString
                if (!file.startsWith("voidrp:")) continue
                assertTrue(file.startsWith("voidrp:v2/"), "$path points at an unsigned picture $file")
                val image = ImageIO.read(beta.getValue("assets/voidrp/textures/" + file.removePrefix("voidrp:")).inputStream())
                val chars = provider.getAsJsonArray("chars").map { it.asString.codePoints().toArray() }
                val cellW = image.width / chars[0].size
                val cellH = image.height / chars.size
                for (row in chars.indices) for (column in chars[0].indices) {
                    // The cell's corners — a glyph in the atlas is its whole cell — at alpha 0.
                    for ((x, y) in listOf(0 to 0, cellW - 1 to 0, 0 to cellH - 1, cellW - 1 to cellH - 1)) {
                        val argb = image.getRGB(column * cellW + x, row * cellH + y)
                        assertEquals(0, argb ushr 24, "$file cell $row,$column corner $x,$y alpha")
                        assertEquals(Signature.MARK, argb shr 16 and 0xFF, "$file cell $row,$column corner mark")
                    }
                }
            }
        }
    }

    @Test
    fun `the ordinary pack is not signed`() {
        val plain = build(beta = false)
        assertTrue(plain.keys.none { it.startsWith("assets/voidrp/textures/v2/") })
    }

    @Test
    fun `no colour the game or a plugin is likely to write passes for an item icon`() {
        val named = listOf(
            0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
            0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF,
        )
        val common = mutableSetOf<Int>()
        common += named
        for (g in 0..255) common += (g shl 16) or (g shl 8) or g
        for (r in 0 until 16) for (g in 0 until 16) for (b in 0 until 16) common += ((r * 17) shl 16) or ((g * 17) shl 8) or (b * 17)
        for (r in 0..255 step 0x33) for (g in 0..255 step 0x33) for (b in 0..255 step 0x33) common += (r shl 16) or (g shl 8) or b
        // The experience level's green and the client's own interface greys.
        common += listOf(0x80FF20, 0x7EFC20, 0xE0E0E0, 0xA0A0A0, 0x404040, 0x808080, 0x707070, 0xC6C6C6, 0x8B8B8B, 0x373737, 0xFFFFA0, 0xFFCC00)
        // And every one's shadow, a quarter as bright.
        common += common.map { c -> ((c shr 16 and 255) / 4 shl 16) or ((c shr 8 and 255) / 4 shl 8) or ((c and 255) / 4) }
        val passing = common.filter { Signature.iconCheck(it shr 13 and 0x7FF) == (it and 0x1FFF) }
        assertTrue(passing.isEmpty(), "taken for an icon: ${passing.map { "#%06X".format(it) }}")
    }

    @Test
    fun `an item icon's check depends on its height`() {
        val checks = (0 until 2048).map { Signature.iconCheck(it) }.toSet()
        assertTrue(checks.size > 1900, "${checks.size} distinct checks over 2048 heights")
    }
}
