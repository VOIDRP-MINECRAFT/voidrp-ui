package ru.voidrp.ui.preview

import java.awt.AlphaComposite
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipFile
import javax.imageio.ImageIO
import ru.voidrp.ui.layout.Layout
import ru.voidrp.ui.layout.View
import ru.voidrp.ui.layout.Viewport
import ru.voidrp.ui.pack.Glyphs
import ru.voidrp.ui.pack.Icons
import ru.voidrp.ui.pack.TextFonts
import ru.voidrp.ui.render.Box
import ru.voidrp.ui.render.CornerPiece
import ru.voidrp.ui.render.Label
import ru.voidrp.ui.render.Node
import ru.voidrp.ui.render.Painter
import ru.voidrp.ui.render.Rect
import ru.voidrp.ui.render.Sprite
import ru.voidrp.ui.style.Paint

/**
 * Draws a page to a PNG, the way the client would — without a client.
 *
 * Designing an interface by asking someone to log in, open it and send a screenshot is a
 * slow way to move a button four pixels. Everything needed to draw the page is already on
 * this side: the layout produces exact geometry and the font sheets are the ones the
 * client is given, so the same page can be rendered here and looked at directly.
 *
 * It is deliberately faithful rather than pretty. Colours are quantised to the ten bits
 * that survive the trip, opacity to its sixteen steps, and what the client would throw
 * away is thrown away here too — what shows up in the picture is what shows up in the game.
 *
 * ```kotlin
 * Preview.render(MyPage(), File("my-page.png"))                        // 16:9
 * Preview.render(MyPage(), File("narrow.png"), Viewport.parse("4:3")!!)
 * ```
 *
 * Item pictures are the one thing the server does not have — they live in the client and
 * the pack never carries them. Point `VOIDRP_CLIENT_JAR` at a client jar to have them
 * drawn; without it an item is an empty slot.
 */
object Preview {

    init {
        // A server has no display, and AWT that thinks it might have one can refuse to
        // start. Nothing here needs a window — the picture is drawn straight into memory.
        runCatching { System.setProperty("java.awt.headless", "true") }
    }

    /**
     * Draws a page for one screen shape.
     *
     * The page is told what it is being drawn on first, the same way a session tells it,
     * so whatever it decides by the width of the screen — how many columns, how wide the
     * rail — is what ends up in the picture.
     */
    fun render(page: ru.voidrp.ui.page.Page, target: File, viewport: Viewport = Viewport.DEFAULT) {
        page.viewportHint = viewport
        render(page.view(), target, viewport)
    }

    fun render(view: View, target: File, viewport: Viewport = Viewport.DEFAULT) {
        val placement = Layout.centred(view, viewport.width, viewport.height)
        // A list of what ended up where, beside the picture: measuring a layout by eye on a
        // screenshot is how a row sixty-four units tall gets mistaken for ninety.
        File(target.parentFile, target.nameWithoutExtension + ".txt").writeText(
            buildString {
                placement.regions.forEach { appendLine("region ${it.id}: ${it.width}×${it.height} @ ${it.x},${it.y}") }
                placement.nodes.forEach { node ->
                    when (node) {
                        is Box -> appendLine("box ${node.width}×${node.height} @ ${node.x},${node.y}")
                        is Label -> appendLine("text \"${node.text}\" ${node.size} @ ${node.x},${node.y}")
                        is Sprite -> appendLine("sprite ${node.font ?: "shape"} @ ${node.x},${node.y} +${node.advance}")
                        else -> Unit
                    }
                }
            }
        )
        val nodes = Painter.flatten(placement.nodes)
        val image = BufferedImage(viewport.width, viewport.height, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)

        // A dull world behind the page, so opacity can be judged rather than guessed at.
        for (y in 0 until viewport.height) {
            g.color = Color(40 + y / 40, 46 + y / 48, 58 + y / 64)
            g.drawLine(0, y, viewport.width, y)
        }

        nodes.forEach { node -> draw(g, image, node) }
        g.dispose()
        ImageIO.write(image, "PNG", target)
    }

    private fun draw(g: java.awt.Graphics2D, image: BufferedImage, node: Node) {
        when (node) {
            is Rect -> {
                g.composite = AlphaComposite.SrcOver
                g.color = colourOf(node.paint)
                g.fillRect(node.x, node.y, node.width, node.height)
            }

            // The graphics card blends a gradient between its ends; so does the preview.
            is ru.voidrp.ui.render.GradientRect -> {
                val pair = ru.voidrp.ui.style.Gradients.table.getOrNull(node.index)
                if (pair != null) {
                    g.composite = AlphaComposite.SrcOver
                    val (x2, y2) = if (node.vertical) node.x.toFloat() to (node.y + node.height).toFloat()
                        else (node.x + node.width).toFloat() to node.y.toFloat()
                    g.paint = java.awt.GradientPaint(
                        node.x.toFloat(), node.y.toFloat(), colourOf(pair.from),
                        x2, y2, colourOf(pair.to),
                    )
                    g.fillRect(node.x, node.y, node.width, node.height)
                }
            }

            is CornerPiece -> {
                // The very picture the pack ships, tinted by the glyph's colour.
                val level = Glyphs.alphaLevel(node.paint.alpha)
                if (level > 0) {
                    val tile = ru.voidrp.ui.pack.Corners.image(node.radius, node.corner, node.ring, level)
                    val colour = quantise(node.paint.rgb)
                    for (y in 0 until tile.height) for (x in 0 until tile.width) {
                        val alpha = (tile.getRGB(x, y) ushr 24) / 255.0
                        if (alpha > 0.0) blend(image, node.x + x, node.y + y, colour, alpha)
                    }
                }
            }

            is Label -> drawText(image, node)

            // An item the server has no texture for — they live in the client, and the
            // pack never carries them. A slot with the "package" icon in it says that,
            // where an empty rectangle only looks like something went wrong.
            is Sprite -> if (icon(node) == null && node.font?.startsWith("icons_") == true) {
                placeholder(g, image, node)
            } else icon(node)?.let { picture ->
                val size = node.font?.substringAfterLast('_')?.toIntOrNull() ?: 16
                // A server's own picture keeps its proportions; everything else here is
                // square by construction.
                val width = if (node.font?.startsWith("ui_images_") == true) {
                    Math.round(picture.width.toDouble() * size / picture.height).toInt()
                } else {
                    size
                }
                g.setRenderingHint(
                    RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR,
                )
                g.drawImage(picture, node.x, node.y, width, size, null)
            }

            // A halo tile is the very picture the pack ships, tinted by the glyph's colour.
            is ru.voidrp.ui.render.GlowPiece -> {
                val level = Glyphs.haloLevel(node.paint.alpha)
                if (level > 0) {
                    val tile = ru.voidrp.ui.pack.Glow.image(node.part, node.corner, node.step, level, node.radius)
                    val colour = quantise(node.paint.rgb)
                    for (y in 0 until tile.height) for (x in 0 until tile.width) {
                        val alpha = (tile.getRGB(x, y) ushr 24) / 255.0
                        if (alpha > 0.0) blend(image, node.x + x, node.y + y, colour, alpha)
                    }
                }
            }

            is Box -> Unit
        }
    }

    /** What an item looks like here: its slot, with a parcel in it. */
    private fun placeholder(g: java.awt.Graphics2D, image: BufferedImage, node: Sprite) {
        val size = node.font?.substringAfterLast('_')?.toIntOrNull() ?: 16
        g.composite = AlphaComposite.SrcOver
        g.color = Color(0x6B, 0x77, 0x9A, 40)
        g.fillRoundRect(node.x, node.y, size, size, 4, 4)
        val glyph = ru.voidrp.ui.pack.UiIcons.png("package", (size * 3 / 4).coerceAtLeast(12)) ?: return
        val picture = ImageIO.read(ByteArrayInputStream(glyph)) ?: return
        val inset = (size - picture.width) / 2
        for (y in 0 until picture.height) for (x in 0 until picture.width) {
            val alpha = (picture.getRGB(x, y) ushr 24) / 255.0
            if (alpha > 0.0) blend(image, node.x + inset + x, node.y + inset + y, Color(0x6B, 0x77, 0x9A), alpha * 0.8)
        }
    }

    /** Letters are blitted out of the very sheets the client is sent. */
    private fun drawText(image: BufferedImage, label: Label) {
        val sheet = TextFonts.sheet(label.weight, label.size)
        val atlas = ImageIO.read(ByteArrayInputStream(sheet.png))
        val columns = 16
        val cellWidth = atlas.width / columns
        val cellHeight = sheet.cellHeight
        val colour = quantise(label.colour)
        var pen = label.x

        label.text.forEach { char ->
            if (char == ' ') {
                pen += sheet.spaceAdvance + label.tracking
                return@forEach
            }
            val index = sheet.rows.withIndex().firstNotNullOfOrNull { (row, line) ->
                line.indexOf(char).takeIf { it >= 0 }?.let { row to it }
            } ?: return@forEach
            val (row, column) = index
            for (y in 0 until cellHeight) for (x in 0 until cellWidth) {
                val argb = atlas.getRGB(column * cellWidth + x, row * cellHeight + y)
                val alpha = (argb ushr 24) / 255.0
                if (alpha <= 0.0) continue
                blend(image, pen + x, label.y + y, colour, alpha)
            }
            pen += (sheet.metrics[char]?.advance ?: sheet.spaceAdvance) + label.tracking
        }
    }

    private val jar: ZipFile? by lazy {
        System.getenv("VOIDRP_CLIENT_JAR")?.let(::File)?.takeIf { it.isFile }?.let(::ZipFile)
    }

    private val pictures = mutableMapOf<String, BufferedImage?>()

    private fun icon(sprite: Sprite): BufferedImage? {
        val font = sprite.font ?: return null
        // Our own icons are shipped white and tinted by the glyph's colour, exactly as the
        // client does it.
        if (font.startsWith("ui_icons_")) {
            val size = font.removePrefix("ui_icons_").toIntOrNull() ?: return null
            val name = ru.voidrp.ui.pack.UiIcons.NAMES.getOrNull(sprite.glyph.codePointAt(0) - 0xEA00) ?: return null
            val bytes = ru.voidrp.ui.pack.UiIcons.png(name, size) ?: return null
            val source = ImageIO.read(ByteArrayInputStream(bytes)) ?: return null
            val tint = quantise(sprite.colour)
            val out = BufferedImage(source.width, source.height, BufferedImage.TYPE_INT_ARGB)
            for (y in 0 until source.height) for (x in 0 until source.width) {
                val alpha = source.getRGB(x, y) ushr 24
                out.setRGB(x, y, (alpha shl 24) or (tint.rgb and 0xFFFFFF))
            }
            return out
        }
        // A server's own picture and a player's face go on in their own colours.
        if (font.startsWith("ui_images_")) {
            val name = ru.voidrp.ui.pack.ServerImages.names
                .getOrNull(sprite.glyph.codePointAt(0) - 0xEC00) ?: return null
            val bytes = ru.voidrp.ui.pack.ServerImages.png(name) ?: return null
            return ImageIO.read(ByteArrayInputStream(bytes))
        }
        if (font.startsWith("ui_heads_")) {
            val name = ru.voidrp.ui.pack.PlayerHeads.names
                .getOrNull(sprite.glyph.codePointAt(0) - 0xED00) ?: return null
            val bytes = ru.voidrp.ui.pack.PlayerHeads.textures()[
                ru.voidrp.ui.pack.PlayerHeads.textureName(name),
            ] ?: return null
            return ImageIO.read(ByteArrayInputStream(bytes))
        }
        if (!font.startsWith("icons_")) return null
        val code = sprite.glyph.codePointAt(0) - 0xF000
        val name = Icons.NAMES.getOrNull(code) ?: return null
        return pictures.getOrPut(name) {
            val zip = jar ?: return@getOrPut null
            val entry = zip.getEntry("assets/minecraft/textures/$name.png") ?: return@getOrPut null
            zip.getInputStream(entry).use { ImageIO.read(it) }
        }
    }

    /** What is left of a colour after the ten bits it has to travel in. */
    private fun quantise(rgb: Int): Color {
        val shown = ru.voidrp.ui.style.Palette.nearest(rgb)
        return Color(shown shr 16 and 0xFF, shown shr 8 and 0xFF, shown and 0xFF)
    }

    private fun colourOf(paint: Paint): Color {
        val base = quantise(paint.rgb)
        val steps = Glyphs.ALPHA_LEVELS
        val alpha = Math.round(paint.alpha * steps).toInt().coerceIn(0, steps).toDouble() / steps
        return Color(base.red, base.green, base.blue, Math.round(alpha * 255).toInt())
    }

    /**
     * What the client throws away.
     *
     * Minecraft's text shader discards a fragment fainter than a tenth, and every shape
     * here is a glyph of text — which is how a tint at a sixteenth of opacity looked right
     * in this preview and came out pure black in the game. The pack ships that shader with
     * one line changed, so our own glyphs are only dropped when they are empty; this is
     * the same line, and the two have to agree or the preview goes back to lying.
     */
    private const val DISCARD_BELOW = 0.004

    private fun blend(image: BufferedImage, x: Int, y: Int, colour: Color, alpha: Double) {
        if (x < 0 || y < 0 || x >= image.width || y >= image.height || alpha < DISCARD_BELOW) return
        val under = Color(image.getRGB(x, y))
        fun mix(over: Int, below: Int) = (over * alpha + below * (1 - alpha)).toInt().coerceIn(0, 255)
        image.setRGB(
            x,
            y,
            Color(mix(colour.red, under.red), mix(colour.green, under.green), mix(colour.blue, under.blue)).rgb,
        )
    }
}
