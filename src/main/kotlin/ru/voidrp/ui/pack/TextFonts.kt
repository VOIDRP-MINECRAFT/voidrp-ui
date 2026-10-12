package ru.voidrp.ui.pack

import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The site's own typeface, baked into the pack.
 *
 * Pages should look like the rest of VoidRP, and nothing gives a design away faster than
 * its lettering — so the interface is set in Inter, the face the website and the in-game
 * WebGUI already use, rather than Minecraft's pixel font. Inter is rendered here into
 * bitmap sheets at the sizes pages actually use, which keeps every letter crisp (the
 * client never has to scale one) and keeps the server and the client in perfect agreement
 * about how wide a word is.
 *
 * ### Why the widths matter so much
 *
 * A page is one line of text laid out by the client, and the server has to predict the pen
 * exactly or the page slides sideways. The client advances a bitmap glyph by the width of
 * its ink plus one pixel — not by the typographic advance, which also counts the air on
 * either side of a letter. Both numbers are measured here while the sheet is drawn, and
 * the encoder makes up the difference with spacer glyphs.
 *
 * Inter is used under the SIL Open Font License; see `font/Inter-OFL.txt` in the jar.
 *
 * ### Another face
 *
 * A server whose interface should look like something else — a pixel face for pages that
 * are meant to read as part of the game — names its own files in the `font` section of
 * `theme.yml`; see [Face]. The face is read once, before the pack is built, because the
 * sheets travel in the pack.
 */
object TextFonts {

    /** Weights, named the way a stylesheet names them. */
    enum class Weight(val id: String, val resource: String, val pixel: Boolean = false, val own: Boolean = false) {
        REGULAR("regular", "Inter-Regular.ttf"),
        SEMIBOLD("semibold", "Inter-SemiBold.ttf"),

        BOLD("bold", "Inter-Bold.ttf"),

        /** 800: headings that should carry weight without shouting. */
        EXTRABOLD("extrabold", "Inter-ExtraBold.ttf"),

        /** 900: the page's title, as the site sets it. */
        BLACK("black", "Inter-Black.ttf"),

        /**
         * Silkscreen, a pixel face, for the game-flavoured bits — counts, balances, step
         * numbers — never for running text (it has no Cyrillic). Drawn without smoothing,
         * and always at a whole multiple of its 8-pixel grid: a page asking for 20 gets
         * letters drawn at 16 in a cell of 20, since at 20 its pixels would be two and a
         * half units and come out uneven.
         */
        PIXEL("silk", "Silkscreen-Regular.ttf", pixel = true, own = true),

        /** JetBrains Mono, for commands and anything typed. */
        MONO("mono", "JetBrainsMono-SemiBold.ttf", own = true),
    }

    /**
     * The typeface the sheets are drawn from, and how.
     *
     * [files] names a TrueType file per weight; a weight without one is drawn from the
     * regular file, and with no files at all the face is the Inter the jar carries.
     *
     * [pixel] is for a face drawn on a grid of square pixels. Smoothing is turned off, so
     * every pixel of a letter is either lit or not — smoothed, a pixel face comes out soft
     * and grey at its edges. It stays crisp only at sizes that are whole multiples of the
     * face's own pixel, which is why [sizes] can be given: an eight-pixel face wants
     * something like 8, 16, 24 and 32.
     */
    data class Face(
        val files: Map<Weight, java.io.File> = emptyMap(),
        val pixel: Boolean = false,
        val sizes: List<Int> = INTER_SIZES,
    ) {
        init {
            require(sizes.isNotEmpty() && sizes.all { it > 0 }) { "A face needs at least one size above zero" }
        }

        /** Where the drawing for [weight] comes from, as a stream for [Font.createFont]. */
        internal fun open(weight: Weight): java.io.InputStream {
            // The pixel and the mono faces are ours whatever face a server sets the rest in.
            val file = if (weight.own) null else files[weight] ?: files[Weight.REGULAR]
            if (file != null) return file.inputStream()
            return TextFonts::class.java.getResourceAsStream("/font/${weight.resource}")
                ?: error("The plugin has no font ${weight.resource}")
        }

        companion object {
            /** The face the jar carries. */
            val INTER = Face()

            /**
             * Reads the `font` section of `theme.yml`. File names are looked up in
             * [folder]; a file that is not there is reported and the face falls back to
             * Inter rather than leaving the pages without text.
             */
            fun read(section: org.bukkit.configuration.ConfigurationSection?, folder: java.io.File, warn: (String) -> Unit): Face {
                if (section == null) return INTER
                // The pixel and mono faces are ours: a server's face sets the rest.
                val files = Weight.entries.filter { !it.own }.mapNotNull { weight ->
                    val name = section.getString(weight.id)?.trim().orEmpty()
                    if (name.isEmpty()) return@mapNotNull null
                    val file = java.io.File(folder, name)
                    if (!file.isFile) {
                        warn("Font file ${file.path} for ${weight.id} is missing; the interface stays in Inter.")
                        return INTER
                    }
                    weight to file
                }.toMap()
                if (files.isNotEmpty() && Weight.REGULAR !in files) {
                    warn("The font section names no regular file; the interface stays in Inter.")
                    return INTER
                }
                val sizes = section.getIntegerList("sizes").filter { it > 0 }.distinct().sorted()
                return Face(
                    files = files,
                    pixel = section.getBoolean("pixel", false),
                    sizes = sizes.ifEmpty { INTER_SIZES },
                )
            }
        }
    }

    /** The sizes the site's type scale uses, in canvas units — the site's pixels, near enough. */
    val INTER_SIZES = listOf(10, 12, 14, 16, 20, 28, 40)

    /** The face the sheets are drawn from. Set with [use] before the pack is built. */
    @Volatile
    var face: Face = Face.INTER
        private set

    /** The sizes that are baked; a page asking for another gets the nearest. */
    val SIZES: List<Int> get() = face.sizes

    /**
     * Draws the sheets from [next] from now on.
     *
     * The pack carries the sheets, so this belongs before the pack is built: pages laid
     * out after a change and a pack built before it would disagree about every width.
     */
    @Synchronized
    fun use(next: Face) {
        if (next == face) return
        face = next
        baked = null
    }

    /** A column of air at the left of every cell, so a leaning letter keeps its tail. */
    private const val LEFT_PAD = 1

    /** Padding character for the tail of the last row; the client is never asked to draw it. */
    private const val BLANK = '\u0000'

    /**
     * Everything a Russian interface needs, the accented Latin letters of western Europe,
     * and the punctuation a design reaches for.
     *
     * A character missing here is not drawn at all: the encoder has no width for it and
     * leaves it out, so a German "Händler" came out as "Hndler". Latin-1 covers the
     * accented letters of western Europe.
     */
    private val CHARSET: List<Char> = buildList {
        for (code in 0x21..0x7E) add(code.toChar())
        for (code in 0x410..0x44F) add(code.toChar())
        add('Ё') // Ё
        add('ё') // ё
        // Latin-1 without the no-break space and the soft hyphen, which draw nothing.
        for (code in 0xA1..0xFF) if (code != 0xAD) add(code.toChar())
        // Everything an interface reaches for: dashes, arrows, ticks, the minus sign that
        // is not a hyphen, the triangles a dropdown is marked with, and the quotation
        // marks German and English set.
        "«»—–…·×÷°№±−✓✔✕✖→←↑↓▲▼◀▶•₽©§™„“”‚‘’‹›€".forEach { add(it) }
    }.distinct()

    /** How the client and the encoder each see one character. */
    data class Metric(
        /** What the client will advance the pen by: the width of the ink, plus one. */
        val clientAdvance: Int,
        /** What the text should actually advance by, from the typeface's own metrics. */
        val advance: Int,
    )

    /** One baked sheet: the texture, its grid, and the metrics for everything on it. */
    class Sheet(
        val weight: Weight,
        val size: Int,
        val png: ByteArray,
        val cellHeight: Int,
        val rows: List<String>,
        val metrics: Map<Char, Metric>,
        val spaceAdvance: Int,
    ) {
        val fontName: String get() = fontName(weight, size)
        val textureName: String get() = "font/${weight.id}_$size.png"

        /** How far the pen moves past one character in this sheet. */
        fun advance(char: Char): Int =
            if (char == ' ') spaceAdvance else metrics[char]?.advance ?: spaceAdvance

        fun width(text: String): Int {
            var total = 0
            for (index in text.indices) total += advance(text[index])
            return total
        }
    }

    fun fontName(weight: Weight, size: Int): String = "inter_${weight.id}_$size"

    /** The baked size closest to what a page asked for. */
    fun nearestSize(size: Int): Int = SIZES[sizeIndex(size)]

    /**
     * Sheets by weight and size, in a plain array.
     *
     * Widths are asked for a character at a time, several times over while a page is laid
     * out, so this is one of the hottest paths there is: a map keyed by a pair of values
     * allocated a pair on every letter, which cost more than the measuring did.
     *
     * Baked on first use and again after [use] names another face.
     */
    @Volatile
    private var baked: Array<Array<Sheet>>? = null

    private val sheets: Array<Array<Sheet>>
        get() = baked ?: synchronized(this) {
            baked ?: face.let { current ->
                Array(Weight.entries.size) { weight ->
                    Array(current.sizes.size) { index -> bake(current, Weight.entries[weight], current.sizes[index]) }
                }
            }.also { baked = it }
        }

    fun all(): List<Sheet> = sheets.flatMap { it.asList() }

    fun sheet(weight: Weight, size: Int): Sheet = sheets[weight.ordinal][sizeIndex(size)]

    private fun sizeIndex(size: Int): Int {
        var best = 0
        var bestDistance = Int.MAX_VALUE
        SIZES.forEachIndexed { index, candidate ->
            val distance = Math.abs(candidate - size)
            if (distance < bestDistance) {
                best = index
                bestDistance = distance
            }
        }
        return best
    }

    /** How far the pen moves for one character. */
    fun advance(char: Char, weight: Weight, size: Int): Int = sheet(weight, size).advance(char)

    fun width(text: String, weight: Weight, size: Int): Int = sheet(weight, size).width(text)

    fun known(char: Char, weight: Weight, size: Int): Boolean =
        char == ' ' || sheet(weight, size).metrics.containsKey(char)

    /**
     * The font file for one sheet. Ascent 0 puts the top of a cell on the line's baseline,
     * so a label's y is the top of its line, exactly as a rectangle's y is its top edge.
     */
    fun fontJson(sheet: Sheet): String {
        val chars = sheet.rows.joinToString(", ") { "\"${Fonts.escapeJson(it)}\"" }
        val advances = buildList {
            add("\" \": ${sheet.spaceAdvance}")
            Glyphs.spacers().forEach { (char, advance) -> add("\"${Fonts.escapeJson(char)}\": $advance") }
        }
        return Fonts.compact(
            """{"providers": [{"type": "space", "advances": {${advances.joinToString(", ")}}},
            {"type": "bitmap", "file": "voidrp:${sheet.textureName}", "height": ${sheet.cellHeight},
             "ascent": 0, "chars": [$chars]}]}"""
        )
    }

    /**
     * How a letter is put on its cell: smoothed for an ordinary face, and pixel for pixel
     * for a pixel face, whose edges must stay either lit or dark.
     */
    private fun hints(g: java.awt.Graphics2D, pixel: Boolean) {
        g.setRenderingHint(
            RenderingHints.KEY_TEXT_ANTIALIASING,
            if (pixel) RenderingHints.VALUE_TEXT_ANTIALIAS_OFF else RenderingHints.VALUE_TEXT_ANTIALIAS_ON,
        )
        g.setRenderingHint(
            RenderingHints.KEY_FRACTIONALMETRICS,
            if (pixel) RenderingHints.VALUE_FRACTIONALMETRICS_OFF else RenderingHints.VALUE_FRACTIONALMETRICS_ON,
        )
    }

    /** Draws one weight at one size into a grid of cells and measures every letter. */
    private fun bake(face: Face, weight: Weight, size: Int): Sheet {
        val base = face.open(weight).use { Font.createFont(Font.TRUETYPE_FONT, it) }
        val drawn = if (weight.pixel) pixelGrid(size) else size
        val font = base.deriveFont(drawn.toFloat())

        val pixel = face.pixel || weight.pixel
        val probe = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics()
        hints(probe, pixel)
        probe.font = font
        val frc = probe.fontRenderContext
        val lineMetrics = font.getLineMetrics("Hg", frc)
        val drawnAscent = ceil(lineMetrics.ascent.toDouble()).toInt()
        val drawnHeight = drawnAscent + ceil(lineMetrics.descent.toDouble()).toInt()
        // The cell is as tall as the size asked for, so a line lays out the same whatever the
        // letters are drawn at; smaller letters sit in its middle, on whole units.
        val asked = base.deriveFont(size.toFloat()).getLineMetrics("Hg", frc)
        val cellHeight = maxOf(drawnHeight, ceil(asked.ascent.toDouble()).toInt() + ceil(asked.descent.toDouble()).toInt())
        val ascent = drawnAscent + (cellHeight - drawnHeight) / 2

        // A face that has no drawing for a character would put its placeholder box on the
        // sheet; leaving the character out is honest — it is skipped like any unknown one.
        val charset = CHARSET.filter { font.canDisplay(it) }
        val advances = charset.associateWith { char ->
            font.createGlyphVector(frc, char.toString()).getGlyphMetrics(0).advanceX.toDouble()
        }
        // Every cell is the same size, so the widest letter sets the column width; the
        // extra column keeps antialiasing from bleeding into its neighbour.
        val cellWidth = ceil(advances.values.maxOrNull() ?: 8.0).toInt() + LEFT_PAD + 2
        val spaceAdvance = font.createGlyphVector(frc, " ").getGlyphMetrics(0).advanceX.roundToInt()
        probe.dispose()

        val columns = 16
        val rowCount = (charset.size + columns - 1) / columns
        val image = BufferedImage(cellWidth * columns, cellHeight * rowCount, BufferedImage.TYPE_INT_ARGB)
        val sheet = image.createGraphics()

        val metrics = mutableMapOf<Char, Metric>()
        val rows = mutableListOf<String>()
        charset.chunked(columns).forEachIndexed { row, chunk ->
            val line = StringBuilder()
            chunk.forEachIndexed { column, char ->
                // Each letter is drawn on its own before it joins the sheet. Drawing
                // straight onto the sheet let a letter with a left-leaning tail — Inter's
                // j, for one — reach back into its neighbour's cell, so the client measured
                // that neighbour as wider than the bake did and every word containing an i
                // came out with a gap after it.
                val cell = BufferedImage(cellWidth, cellHeight, BufferedImage.TYPE_INT_ARGB)
                val g = cell.createGraphics()
                hints(g, pixel)
                g.font = font
                g.color = Color.WHITE
                g.drawString(char.toString(), LEFT_PAD.toFloat(), ascent.toFloat())
                g.dispose()
                // A pixel face has no partial pixels to fatten.
                if (!pixel) embolden(cell)

                sheet.drawImage(cell, column * cellWidth, row * cellHeight, null)
                line.append(char)
                metrics[char] = Metric(
                    clientAdvance = inkWidth(cell) + 1,
                    advance = advances.getValue(char).roundToInt() + LEFT_PAD,
                )
            }
            while (line.length < columns) line.append(BLANK)
            rows += line.toString()
        }
        sheet.dispose()

        return Sheet(
            weight = weight,
            size = size,
            png = image.toPng(),
            cellHeight = cellHeight,
            rows = rows,
            metrics = metrics,
            spaceAdvance = spaceAdvance,
        )
    }

    /** The size a pixel face is drawn at for [size]: the nearest whole multiple of its grid, 8 at least. */
    internal fun pixelGrid(size: Int): Int = maxOf(PIXEL_GRID, (size + 3) / PIXEL_GRID * PIXEL_GRID)

    private const val PIXEL_GRID = 8

    /** The client measures a glyph by its rightmost lit column, and so do we. */
    /**
     * Thickens the edges of a letter a little.
     *
     * A browser gamma-corrects the coverage it hands the blender, so its text looks
     * slightly heavier than the same typeface drawn with plain linear antialiasing — which
     * is what we get here. Left alone, white letters on a bright accent came out looking
     * lavender rather than white: the strokes are a pixel and a half wide and half of that
     * is partial coverage, blended with the violet underneath.
     *
     * Raising the coverage to a power below one fattens exactly those partial pixels and
     * leaves the solid middle alone. Widths are measured from the picture afterwards, so
     * the pen still lands where it should.
     */
    private fun embolden(cell: BufferedImage) {
        for (y in 0 until cell.height) for (x in 0 until cell.width) {
            val argb = cell.getRGB(x, y)
            val alpha = argb ushr 24
            if (alpha == 0 || alpha == 255) continue
            val raised = Math.round(Math.pow(alpha / 255.0, COVERAGE_GAMMA) * 255).toInt().coerceIn(0, 255)
            cell.setRGB(x, y, (raised shl 24) or (argb and 0xFFFFFF))
        }
    }

    /** How much the partial pixels of a letter are fattened; one leaves them alone. */
    private const val COVERAGE_GAMMA = 0.72

    private fun inkWidth(cell: BufferedImage): Int {
        for (column in cell.width - 1 downTo 0) {
            for (row in 0 until cell.height) {
                if (cell.getRGB(column, row) ushr 24 != 0) return column + 1
            }
        }
        return 0
    }

    private fun BufferedImage.toPng(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        javax.imageio.ImageIO.write(this, "PNG", out)
        return out.toByteArray()
    }
}
