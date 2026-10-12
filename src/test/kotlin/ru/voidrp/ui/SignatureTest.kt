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
    fun `an item icon's check depends on its height`() {
        val checks = (0 until 2048).map { Signature.iconCheck(it) }.toSet()
        assertTrue(checks.size > 1900, "${checks.size} distinct checks over 2048 heights")
    }
}
