package ru.voidrp.ui.render

import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.format.ShadowColor
import net.kyori.adventure.text.format.TextColor
import ru.voidrp.ui.pack.TextFonts
import ru.voidrp.ui.pack.Glyphs
import ru.voidrp.ui.pack.Shaders
import ru.voidrp.ui.style.Paint
import ru.voidrp.ui.style.Style
import ru.voidrp.ui.style.Theme

/** Anything a page can draw, in canvas units (1820×1024 stretched over the window). */
sealed interface Node {
    val x: Int
    val y: Int
}

/** A filled rectangle. The colour is quantised to RGB 3-4-3, the opacity to eighths. */
data class Rect(
    override val x: Int,
    override val y: Int,
    val width: Int,
    val height: Int,
    val paint: Paint = Paint(0xFFFFFF),
    /**
     * Whether this one drifts by itself.
     *
     * A page is sent once and then sits still. A speck of light behind it should not be:
     * marked as drifting, it carries a marker of its own and the shader works out where it
     * is from the time of day, so a whole field of them moves at the client's frame rate
     * and costs nothing after the page is sent. See [Shaders.MARKER_DRIFT].
     */
    val drift: Boolean = false,
) : Node

/** One rounded corner of a box: a quarter disc filling the inside of that corner. */
data class CornerPiece(
    override val x: Int,
    override val y: Int,
    val radius: Int,
    val corner: Glyphs.Corner,
    val paint: Paint,
    /** An outline rather than a filled quarter — what a border's corner is. */
    val ring: Boolean = false,
) : Node

/**
 * A picture from the pack, drawn at its own colours.
 *
 * The colour bits still carry the vertical position, so the fill has to be white: white
 * leaves a texture exactly as it was baked, which is how a pointer or an item icon keeps
 * its own colours while everything else is tinted.
 */
data class Sprite(
    override val x: Int,
    override val y: Int,
    val glyph: String,
    val advance: Int,
    val colour: Int = 0xFFFFFF,
    /** Which font holds the picture; the shape alphabet when nothing is named. */
    val font: String? = null,
    /**
     * For a picture the client moves by itself — the pointer: the tick its place is given
     * for, and its speed each way as [ru.voidrp.ui.input.MotionCodec] codes. Drawn white.
     */
    val motion: SpriteMotion? = null,
) : Node

/** A place at a tick and a speed; see [ru.voidrp.ui.input.MotionCodec]. */
data class SpriteMotion(val tick: Long, val vx: Int, val vy: Int)

/**
 * A rectangle in one of the theme's gradients, drawn on the graphics card (engine v2):
 * [index] in [ru.voidrp.ui.style.Gradients], running down when [vertical], else across.
 */
data class GradientRect(
    override val x: Int,
    override val y: Int,
    val width: Int,
    val height: Int,
    val index: Int,
    val vertical: Boolean,
) : Node

/**
 * One tile of a halo — a shadow or a glow — around a panel.
 *
 * It is its own kind of shape because how far the pen moves past it depends on the opacity
 * it is drawn at: the faintest columns of a fading picture round away to nothing at low
 * opacity, and the client measures what is left.
 */
data class GlowPiece(
    override val x: Int,
    override val y: Int,
    val part: Glyphs.GlowPart,
    val corner: Glyphs.Corner,
    val step: Int,
    val paint: Paint,
    /** The rounding this tile follows; sides ignore it. */
    val radius: Int = 0,
) : Node

/**
 * A line of text, set in the site's typeface. [size] is in canvas units, which are the
 * site's pixels near enough, so a 14 here is a 14px label there. [y] is the top of the
 * line, like a rectangle's top edge.
 *
 * Text has no opacity of its own — a text component carries none — so use a dimmer colour
 * where a stylesheet would use a lower opacity.
 */
data class Label(
    override val x: Int,
    override val y: Int,
    val text: String,
    val size: Int = 16,
    val colour: Int = Theme.INK,
    val weight: TextFonts.Weight = TextFonts.Weight.REGULAR,
    /** Extra air after every letter — what a stylesheet calls letter-spacing. */
    val tracking: Int = 0,
) : Node {
    val width: Int get() = TextFonts.width(text, weight, size) + tracking * (text.length - 1).coerceAtLeast(0)
}

/**
 * A styled container — the thing pages are actually written with.
 *
 * It owns a rectangle of the canvas and a [Style]; [Painter] turns the two into the shapes
 * the client draws. Children are placed relative to the inside of the padding, so moving a
 * box moves everything in it.
 */
data class Box(
    override val x: Int,
    override val y: Int,
    val width: Int,
    val height: Int,
    val style: Style = Theme.card,
    val children: List<Node> = emptyList(),
) : Node

/**
 * Turns nodes into the single line of text the client draws.
 *
 * The client lays the line out left to right, so horizontal placement is spacer glyphs
 * that move its pen; rectangles are split into power-of-two pieces baked into the font;
 * and every glyph's colour carries its y and fill for the shader to read. Opacity is the
 * one thing not in the colour: it picks which of the shape fonts the run is written in.
 */
object GlyphEncoder {

    private const val Y_MAX = (1 shl Shaders.Y_BITS) - 1

    /** How far past the canvas's left edge anything is drawn — the bleed, and room to spare. */
    private const val DRAWN_MARGIN = 1024

    /** And how far right: wider than any window a unit can be square on. */
    private const val DRAWN_WIDTH = 8192

    /**
     * The line being built, and what makes it small enough to send.
     *
     * A page is thousands of runs, and each one used to carry its own font and its own
     * "no shadow" — eighty bytes of packet for a rectangle. Both are inherited from a
     * parent, so the shadow is said once at the top and the font once per stretch of runs
     * that share it. The home page went from nearly three hundred kilobytes on the wire to
     * a third of that, and nothing about what is drawn changed.
     */
    private class Line {
        private val root = Component.text()
            // The shadow is separate vertices in a darkened colour the shader cannot
            // recognise; left alone it would sit stranded where the text was laid out.
            .shadowColor(ShadowColor.none())
        private var font: Key? = null
        private var group: TextComponent.Builder? = null
        private var colour: TextColor? = null
        private val pending = StringBuilder()

        fun add(text: String, font: Key, colour: TextColor?) {
            if (text.isEmpty()) return
            // One shape often turns into several glyphs of the same colour — a rectangle is
            // powers of two side by side — and consecutive ones join into a single run
            // rather than repeating the colour for each.
            if (font == this.font && colour == this.colour) {
                pending.append(text)
                return
            }
            close()
            if (font != this.font) {
                flush()
                this.font = font
                group = Component.text().font(font)
            }
            this.colour = colour
            pending.append(text)
        }

        private fun close() {
            if (pending.isEmpty()) return
            val piece = Component.text(pending.toString())
            group!!.append(colour?.let { piece.color(it) } ?: piece)
            pending.setLength(0)
        }

        private fun flush() {
            close()
            group?.let { root.append(it) }
            group = null
        }

        fun build(): Component {
            flush()
            return root.build()
        }

    }

    /**
     * Turns shapes into the one line of text that draws them.
     *
     * [centre] is the canvas x that sits in the middle of the screen — half the width the
     * page was laid out for. The boss bar centres its title, so the pen starts there, and
     * the shader needs no page width of its own: the same shader draws a page laid out for
     * any screen.
     */
    /** Set while [v2] runs: glyphs are written for engine v2 (see [ru.voidrp.ui.pack.Signature]). */
    private val engineV2 = ThreadLocal.withInitial { false }

    /**
     * Encodes for engine v2 inside [block] when [on]: the colour is all data — y + 64, an
     * eleven-bit colour code and flags — because a glyph is known by its picture; the moving
     * pointer has a picture of its own, and an item icon carries a check of its height.
     */
    fun <T> v2(on: Boolean, block: () -> T): T {
        if (!on) return block()
        val before = engineV2.get()
        engineV2.set(true)
        try {
            // And the colours chosen from what engine v2 can draw: the grid and the theme's own.
            return ru.voidrp.ui.style.Palette.extended(true, block)
        } finally {
            engineV2.set(before)
        }
    }

    @JvmOverloads
    fun encode(nodes: List<Node>, centre: Int = 0, lift: Int = 0): Component {
        val line = Line()
        var pen = centre

        // A bar below the first draws its line [lift] units lower, so everything on it is
        // carried that much higher to land where it was meant to.
        val flat = Painter.flatten(nodes)
        val placed = if (lift == 0) flat else flat.map { Painter.moved(it, 0, -lift) }
        for (node in placed) {
            pen = when (node) {
                is Rect -> appendRect(line, node, pen)
                is CornerPiece -> appendCorner(line, node, pen)
                is GlowPiece -> appendGlow(line, node, pen)
                is Label -> appendLabel(line, node, pen)
                is Sprite -> appendSprite(line, node, pen)
                is GradientRect -> appendGradient(line, node, pen)
                is Box -> pen // Painter has already expanded every box.
            }
        }
        // Bring the pen back to where it started so the whole line is zero wide: the boss
        // bar centres its title, and a zero-width line starts exactly at the centre of the
        // screen, which is what the shader measures x from.
        line.add(Glyphs.moveBy(centre - pen), shapeFont(Glyphs.ALPHA_LEVELS), null)
        return line.build()
    }

    private fun appendRect(line: Line, rect: Rect, penIn: Int): Int {
        val level = Glyphs.alphaLevel(rect.paint.alpha)
        if (rect.width <= 0 || rect.height <= 0 || level == 0) return penIn
        var pen = penIn
        val fill = quantise(rect.paint.rgb)
        // Only where the pack carries the branch that moves it. Without it the marker
        // would mean nothing to the shader, and a speck would be drawn as an ordinary
        // letter at the pen — so it is sent as an ordinary static shape instead.
        val drifts = rect.drift && Shaders.particles

        // Only what can be on the screen. A rectangle is cut into pieces a few hundred units
        // at most, and one that ran millions of units long — a layout mistake, but one that
        // happened — was cut by a recursion that ran out of stack and took the server
        // thread down with it.
        val left = rect.x.coerceAtLeast(-DRAWN_MARGIN)
        val top = rect.y.coerceAtLeast(-Shaders.SHIFT)
        val right = minOf(rect.x.toLong() + rect.width, DRAWN_WIDTH.toLong()).toInt()
        val bottom = minOf(rect.y.toLong() + rect.height, (Shaders.CANVAS_HEIGHT + Shaders.SHIFT).toLong()).toInt()
        if (right <= left || bottom <= top) return penIn
        val tiles = mutableListOf<Tile>()
        tile(left, top, right - left, bottom - top, tiles)
        for (piece in tiles) {
            val colour = TextColor.color(pack(piece.top, fill, drifts))
            line.add(Glyphs.moveBy(piece.left - pen) + Glyphs.rect(piece.w, piece.h), shapeFont(level), colour)
            pen = piece.left + Glyphs.rectAdvance(piece.w)
        }
        return pen
    }

    /** One rectangle of the alphabet: 2^[w] by 2^[h], with its top-left corner on the canvas. */
    private data class Tile(val left: Int, val top: Int, val w: Int, val h: Int)

    /**
     * Cuts a rectangle into pieces the alphabet actually has.
     *
     * Each step takes the largest piece that fits in the corner, narrowed until its sides
     * are within [Glyphs.MAX_ASPECT_EXP] of each other, then fills the strip to its right
     * and everything below it the same way. Doing both sides together matters: choosing
     * rows first and columns after left a four-pixel column a thousand pixels tall at the
     * edge of a full-screen fill — a shape with no glyph, which simply went missing.
     */
    private fun tile(x: Int, y: Int, width: Int, height: Int, out: MutableList<Tile>) {
        if (width <= 0 || height <= 0) return
        var w = minOf(highestPower(width), Glyphs.MAX_EXP)
        var h = minOf(highestPower(height), Glyphs.MAX_EXP)
        if (w - h > Glyphs.MAX_ASPECT_EXP) w = h + Glyphs.MAX_ASPECT_EXP
        if (h - w > Glyphs.MAX_ASPECT_EXP) h = w + Glyphs.MAX_ASPECT_EXP
        val pieceWidth = 1 shl w
        val pieceHeight = 1 shl h

        out += Tile(x, y, w, h)
        tile(x + pieceWidth, y, width - pieceWidth, pieceHeight, out)
        tile(x, y + pieceHeight, width, height - pieceHeight, out)
    }

    private fun appendCorner(line: Line, piece: CornerPiece, penIn: Int): Int {
        val level = Glyphs.alphaLevel(piece.paint.alpha)
        if (piece.radius !in Glyphs.RADII || level == 0) return penIn
        val colour = TextColor.color(pack(piece.y, quantise(piece.paint.rgb)))
        val shape = if (piece.ring) {
            Glyphs.ringCorner(piece.radius, piece.corner)
        } else {
            Glyphs.corner(piece.radius, piece.corner)
        }
        val glyph = Glyphs.moveBy(piece.x - penIn) + shape
        line.add(glyph, shapeFont(level), colour)
        return piece.x + ru.voidrp.ui.pack.Corners.advance(piece.radius, piece.corner, piece.ring, level)
    }

    /**
     * Whether a gradient this long and this thin can go on the card. Along its length the
     * alphabet reaches 1024 units (the far end trimmed by at most half), and across it a glyph
     * is at least 1/128 of its length: a hairline 600 units long would come out eight units
     * thick, so it is drawn in stripes instead.
     */
    fun gradientFits(length: Int, across: Int): Boolean {
        if (length <= 0 || across <= 0 || length > (1 shl Glyphs.GRAD_MAX_EXP)) return false
        val k = 32 - Integer.numberOfLeadingZeros((length - 1).coerceAtLeast(0))
        return across >= 1 shl (k - Glyphs.MAX_ASPECT_EXP).coerceAtLeast(0)
    }

    /**
     * A gradient: one glyph along its length, the next power of two up with the far end
     * trimmed by the shader, and as many across as it takes — the last one moved back to
     * overlap rather than left short when what is left is too thin for the alphabet.
     */
    private fun appendGradient(line: Line, node: GradientRect, penIn: Int): Int {
        val length = if (node.vertical) node.height else node.width
        val across = if (node.vertical) node.width else node.height
        if (length <= 0 || across <= 0) return penIn
        val k = (32 - Integer.numberOfLeadingZeros((length - 1).coerceAtLeast(0))).coerceIn(0, Glyphs.GRAD_MAX_EXP)
        val full = 1 shl k
        val trim = if (k == Glyphs.GRAD_MAX_EXP) ((full - length) / 2).coerceIn(0, 255) else (full - length).coerceIn(0, 255)
        val minExp = (k - Glyphs.MAX_ASPECT_EXP).coerceAtLeast(0)
        val font = Key.key("voidrp", Glyphs.GRADIENT_FONT)
        var pen = penIn
        var offset = 0
        while (offset < across) {
            var j = minOf(highestPower(across - offset), k + Glyphs.MAX_ASPECT_EXP, Glyphs.GRAD_MAX_EXP)
            var at = offset
            if (j < minExp) {
                j = minExp
                at = (across - (1 shl j)).coerceAtLeast(0)
            }
            val size = 1 shl j
            val x = if (node.vertical) node.x + at else node.x
            val y = if (node.vertical) node.y else node.y + at
            val glyph = if (node.vertical) Glyphs.gradientVertical(j, k) else Glyphs.gradientHorizontal(k, j)
            val colour = TextColor.color(
                ((y + V2_Y_OFFSET).coerceIn(0, 2047) shl 13) or ((node.index and 31) shl 8) or trim,
            )
            line.add(Glyphs.moveBy(x - pen) + glyph, font, colour)
            pen = x + Glyphs.rectAdvance(if (node.vertical) j else k)
            offset = at + size
        }
        return pen
    }

    private fun appendSprite(line: Line, sprite: Sprite, penIn: Int): Int {
        val font = sprite.font ?: Glyphs.fontName(Glyphs.ALPHA_LEVELS)
        val v2 = engineV2.get()
        val colour = TextColor.color(
            when {
                sprite.motion != null && v2 -> packMotionV2(sprite.y, sprite.motion)
                sprite.motion != null -> packMotion(sprite.y, sprite.motion)
                // The client's own item textures cannot be signed: a check instead.
                v2 && font.startsWith(ICON_FONT_PREFIX) -> packIconV2(sprite.y)
                else -> pack(sprite.y, quantise(sprite.colour))
            },
        )
        // A moving pointer is its own picture under engine v2.
        val glyph = if (v2 && sprite.motion != null && sprite.glyph == Glyphs.cursor()) Glyphs.cursorMoving() else sprite.glyph
        // The move to the right place is written in the shape alphabet, which every font
        // of ours carries, so the picture and the step before it are one run.
        line.add(Glyphs.moveBy(sprite.x - penIn) + glyph, Key.key("voidrp", font), colour)
        return sprite.x + sprite.advance
    }

    private fun appendGlow(line: Line, piece: GlowPiece, penIn: Int): Int {
        val level = Glyphs.haloLevel(piece.paint.alpha)
        if (level == 0) return penIn
        val colour = TextColor.color(pack(piece.y, quantise(piece.paint.rgb)))
        val glyph = Glyphs.moveBy(piece.x - penIn) +
            Glyphs.glow(piece.part, piece.corner, piece.step, piece.radius)
        line.add(glyph, shapeFont(level), colour)
        return piece.x + ru.voidrp.ui.pack.Glow.advance(piece.part, piece.corner, piece.step, level, piece.radius)
    }

    /**
     * A label is one run in one font: each letter followed by the spacer that makes up the
     * difference between the ink the client measures and the advance the typeface asks for.
     */
    private fun appendLabel(line: Line, label: Label, penIn: Int): Int {
        val size = TextFonts.nearestSize(label.size)
        val sheet = TextFonts.sheet(label.weight, size)
        val colour = TextColor.color(pack(label.y, quantise(label.colour)))
        val font = Key.key("voidrp", sheet.fontName)
        var pen = penIn

        val run = StringBuilder(Glyphs.moveBy(label.x - pen))
        pen = label.x
        for (char in label.text) {
            if (char == ' ') {
                run.append(char)
                run.append(Glyphs.moveBy(label.tracking))
                pen += sheet.spaceAdvance + label.tracking
                continue
            }
            val metric = sheet.metrics[char] ?: continue
            run.append(char)
            run.append(Glyphs.moveBy(metric.advance - metric.clientAdvance + label.tracking))
            pen += metric.advance + label.tracking
        }

        line.add(run.toString(), font, colour)
        return pen
    }

    /** The exponent of the largest power of two that fits in [value]. */
    private fun highestPower(value: Int): Int =
        if (value <= 0) 0 else 31 - Integer.numberOfLeadingZeros(value)

    private fun shapeFont(level: Int): Key = Key.key("voidrp", Glyphs.fontName(level))

    /** 0xRRGGBB → RGB 3-4-3. Rounded: truncation turned dark navy #0B1220 into green-black. */
    private fun quantise(rgb: Int): Int = ru.voidrp.ui.style.Palette.code(rgb)

    /**
     * Marker nibble, then y (10 bits), then fill (10 bits). One step is one canvas unit,
     * so a y survives the trip untouched and pieces of the same panel always meet exactly.
     *
     * A y a little above the canvas — which is where a lifted bar puts the top of the
     * screen — goes with the shifted marker, [Shaders.SHIFT] units low.
     */
    /**
     * A moving glyph: 22 bits of [ru.voidrp.ui.input.MotionCodec.data], the top two chosen
     * by which of the four motion markers it carries.
     */
    internal fun packMotion(y: Int, motion: SpriteMotion): Int {
        val data = ru.voidrp.ui.input.MotionCodec.data(
            ru.voidrp.ui.input.MotionCodec.yStep(y),
            (motion.tick % ru.voidrp.ui.input.MotionCodec.TICK_WRAP).toInt(),
            motion.vx,
            motion.vy,
        )
        val marker = Shaders.MARKER_MOTION_FIRST + (data shr 20)
        val colour = (marker shl 20) or (data and 0xFFFFF)
        if (!isGrey(colour)) return colour
        // A grey is never ours to the shader (see [isGrey]). Nudge the least telling bit: the
        // speed one step for a segment, the place one step for a hold (whose speeds are a code).
        val hold = (data and 63) == ru.voidrp.ui.input.MotionCodec.HOLD &&
            ((data shr 6) and 63) == ru.voidrp.ui.input.MotionCodec.HOLD
        return colour xor (if (hold) 1 shl 14 else 1)
    }

    /**
     * Whether a colour is a pure grey (red = green = blue).
     *
     * The client draws its own interface in greys that land on our markers — the debug
     * screen and the chat box in #E0E0E0, disabled widgets in #808080 and #707070 — so the
     * shader refuses every grey, and nothing we send may be one.
     */
    internal fun isGrey(colour: Int): Boolean {
        val r = (colour shr 16) and 255
        val g = (colour shr 8) and 255
        val b = colour and 255
        return r == g && g == b
    }

    /** Item icons' fonts (see [ru.voidrp.ui.pack.Icons.fontName]). */
    private const val ICON_FONT_PREFIX = "icons_"

    /** Engine v2, standard: y + 64 (11 bits) · colour code (11) · flags (2: drift). */
    internal fun packV2(y: Int, code: Int, drift: Boolean): Int =
        ((y + V2_Y_OFFSET).coerceIn(0, 2047) shl 13) or ((code and 0x7FF) shl 2) or (if (drift) 1 else 0)

    /** Engine v2, an item icon: y + 64 (11 bits) · a 13-bit check of it. */
    internal fun packIconV2(y: Int): Int {
        val y11 = (y + V2_Y_OFFSET).coerceIn(0, 2047)
        return (y11 shl 13) or ru.voidrp.ui.pack.Signature.iconCheck(y11)
    }

    /** Engine v2, the moving pointer: its motion data as it is, the picture says what it is. */
    internal fun packMotionV2(y: Int, motion: SpriteMotion): Int = ru.voidrp.ui.input.MotionCodec.data(
        ru.voidrp.ui.input.MotionCodec.yStep(y),
        (motion.tick % ru.voidrp.ui.input.MotionCodec.TICK_WRAP).toInt(),
        motion.vx,
        motion.vy,
    )

    /** How far below zero engine v2's y reaches: what [Shaders.SHIFT] is to the first engine. */
    private const val V2_Y_OFFSET = 64

    internal fun pack(y: Int, fill: Int, drift: Boolean = false): Int {
        if (engineV2.get()) return packV2(y, fill, drift && Shaders.particles)
        val shifted = y < 0
        val qy = if (shifted) (y + Shaders.SHIFT).coerceAtLeast(0) else y.coerceAtMost(Y_MAX)
        val marker = when {
            shifted && drift -> Shaders.MARKER_DRIFT_SHIFTED
            shifted -> Shaders.MARKER_SHIFTED
            drift -> Shaders.MARKER_DRIFT
            else -> Shaders.MARKER
        }
        val colour = (marker shl 20) or (qy shl Shaders.COLOUR_BITS) or fill
        // A grey is never ours to the shader; one step of blue in the fill is invisible.
        return if (isGrey(colour)) colour xor 1 else colour
    }
}
