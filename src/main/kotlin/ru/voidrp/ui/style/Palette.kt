package ru.voidrp.ui.style

import java.util.concurrent.ConcurrentHashMap
import ru.voidrp.ui.pack.Glyphs

/**
 * The colours the transport can actually carry, and how to land on the right one.
 *
 * Ten bits of the glyph's colour are the fill: three for red, four for green, three for
 * blue. Rounding each channel on its own is the obvious way to land on that grid and the
 * wrong one at the dark end, where the steps are as large as the colour itself. The
 * panel colour `#141033` — a dark violet — has 20 of red, 16 of green and 51 of blue;
 * round each channel to its nearest step and red climbs to 36 while blue falls to 36. The
 * numbers are as close as they can be and the colour is no longer violet: it comes out a
 * warm grey, which is how a lilac card ends up looking brown.
 *
 * So the choice is made over the whole colour rather than one channel at a time: of the
 * eight steps around the target, take the one that looks nearest. "Looks" is Oklab, where
 * a straight distance matches what the eye reports — in it, the blue-violet neighbour wins
 * over the numerically closer grey one.
 */
object Palette {

    private const val RED_STEPS = 7
    private const val GREEN_STEPS = 15
    private const val BLUE_STEPS = 7

    private val cache = ConcurrentHashMap<Int, Int>()
    private val expressed = ConcurrentHashMap<Long, Paint>()
    private val cacheExtended = ConcurrentHashMap<Int, Int>()
    private val expressedExtended = ConcurrentHashMap<Long, Paint>()

    /**
     * Engine v2's colours past the grid, at codes 1024 and up: eleven bits of colour, the grid
     * in the first ten and these — the theme's own colours exact, their shades and tints, a fine
     * ramp through the dark end where an interface lives — in the rest. Built from the theme
     * ([build]) before the pack is, since the shader carries them.
     */
    @Volatile
    var extras: IntArray = IntArray(0)
        private set

    private val extendedMode = ThreadLocal.withInitial { false }

    /** Whether colours are being chosen for engine v2 on this thread (see [extended]). */
    val isExtended: Boolean get() = extendedMode.get()

    /** Runs [block] choosing colours for engine v2 when [on]: from the grid and [extras] both. */
    fun <T> extended(on: Boolean, block: () -> T): T {
        val before = extendedMode.get()
        if (before == on) return block()
        extendedMode.set(on)
        try {
            return block()
        } finally {
            extendedMode.set(before)
        }
    }

    /**
     * Makes [extras] from the theme: every colour it names exactly, each one's shades towards
     * black and tints towards white, a fine ramp from black through the theme's ground and
     * surface, and an even cube for anything else a page asks for — 1024 colours in all.
     * [themeColours] starts with the ground and the surface.
     */
    fun build(themeColours: List<Int>) {
        val out = LinkedHashSet<Int>()
        val named = (themeColours + listOf(0x000000, 0xFFFFFF)).map { it and 0xFFFFFF }.distinct()
        out += named
        for (colour in named) {
            for (i in 1..15) out += mixLinear(colour, 0x000000, i / 16.0)
            for (i in 1..8) out += mixLinear(colour, 0xFFFFFF, i / 9.0)
        }
        // Through the dark end in fine steps: where the eye tells surfaces apart by a unit.
        val ground = themeColours.getOrElse(0) { 0x05060D }
        val surface = themeColours.getOrElse(1) { 0x0F1526 }
        for (i in 0..47) out += mixLinear(0x000000, ground, i / 47.0)
        for (i in 0..47) out += mixLinear(ground, surface, i / 47.0)
        for (i in 0..47) out += mixLinear(surface, 0x3A4466, i / 47.0)
        // An even cube for whatever else is asked for.
        for (r in 0 until 7) for (g in 0 until 7) for (b in 0 until 7) {
            out += ((r * 255 / 6) shl 16) or ((g * 255 / 6) shl 8) or (b * 255 / 6)
        }
        val list = out.take(1024).toMutableList()
        while (list.size < 1024) list += 0x000000
        extras = list.toIntArray()
        cacheExtended.clear()
        expressedExtended.clear()
    }

    /** Mixes in linear light, as a display does — a straight average of sRGB darkens midtones. */
    private fun mixLinear(a: Int, b: Int, t: Double): Int {
        fun channel(shift: Int): Int {
            val x = linear(a shr shift and 0xFF)
            val y = linear(b shr shift and 0xFF)
            val v = x + (y - x) * t
            val s = if (v <= 0.0031308) v * 12.92 else 1.055 * Math.pow(v, 1 / 2.4) - 0.055
            return Math.round(s * 255).toInt().coerceIn(0, 255)
        }
        return (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun searchExtended(rgb: Int): Int {
        val target = oklab(rgb shr 16 and 0xFF, rgb shr 8 and 0xFF, rgb and 0xFF)
        var best = search(rgb)
        var bestDistance = distance(target, rgbOf(best))
        extras.forEachIndexed { index, colour ->
            val d = distance(target, colour)
            if (d < bestDistance) {
                bestDistance = d
                best = 1024 + index
            }
        }
        return best
    }

    private fun distance(target: DoubleArray, colour: Int): Double {
        val lab = oklab(colour shr 16 and 0xFF, colour shr 8 and 0xFF, colour and 0xFF)
        return (lab[0] - target[0]) * (lab[0] - target[0]) +
            (lab[1] - target[1]) * (lab[1] - target[1]) +
            (lab[2] - target[2]) * (lab[2] - target[2])
    }

    /** The ten bits to send for a colour: RGB 3-4-3. */
    fun code(rgb: Int): Int =
        if (isExtended && extras.isNotEmpty()) cacheExtended.getOrPut(rgb and 0xFFFFFF) { searchExtended(rgb) }
        else cache.getOrPut(rgb and 0xFFFFFF) { search(rgb) }

    /** The colour the client will actually draw for a code — what the eye will see. */
    fun rgbOf(code: Int): Int {
        if (code >= 1024) return extras.getOrElse(code - 1024) { 0 }
        val r = Math.round((code shr 7 and 7) * 255.0 / RED_STEPS).toInt()
        val g = Math.round((code shr 3 and 15) * 255.0 / GREEN_STEPS).toInt()
        val b = Math.round((code and 7) * 255.0 / BLUE_STEPS).toInt()
        return (r shl 16) or (g shl 8) or b
    }

    /** The colour a paint will really come out as, for anything that has to match it. */
    fun nearest(rgb: Int): Int = rgbOf(code(rgb))

    /**
     * How to draw [target] when [over] is known to be behind it.
     *
     * Naming a colour outright spends the whole budget on one axis: ten bits, and at the
     * dark end of them the steps are as coarse as the colours a dark interface is made of
     * — a page at #060711 and a card at #090b16 both land on the same entry, and the card
     * stops being a card. Opacity is a second axis with sixteen steps of its own, and what
     * the eye sees is the two composed. So both are chosen together: of every palette
     * colour at every opacity, the pair whose result over [over] looks nearest.
     *
     * It lands the site's own surface colours within a unit or two, where naming them
     * missed by ten to twenty.
     */
    fun express(target: Int, over: Int, after: Int? = null): Paint {
        val key = (target.toLong() shl 40) or (over.toLong() shl 16) or ((after ?: -1).toLong() and 0xFFFF)
        return (if (isExtended && extras.isNotEmpty()) expressedExtended else expressed)
            .getOrPut(key) { searchExpressed(target, over, after) }
    }

    private fun searchExpressed(target: Int, over: Int, after: Int?): Paint {
        var best = Paint(nearest(target))
        var bestDistance = Double.MAX_VALUE
        val wanted = oklab(target shr 16 and 0xFF, target shr 8 and 0xFF, target and 0xFF)
        // In a wash, what the eye picks out is not a stripe being a unit off the colour it
        // wanted — it is one stripe sitting far from the next. So where two pairs are
        // nearly as good, the one that follows on from the stripe before wins.
        val previous = after?.let { oklab(it shr 16 and 0xFF, it shr 8 and 0xFF, it and 0xFF) }
        val codes = if (isExtended && extras.isNotEmpty()) 0 until 2048 else 0 until 1024
        for (code in codes) {
            val colour = rgbOf(code)
            for (step in Glyphs.MIN_ALPHA_LEVEL..Glyphs.ALPHA_LEVELS) {
                val alpha = step.toDouble() / Glyphs.ALPHA_LEVELS
                val r = mix(colour shr 16 and 0xFF, over shr 16 and 0xFF, alpha)
                val g = mix(colour shr 8 and 0xFF, over shr 8 and 0xFF, alpha)
                val b = mix(colour and 0xFF, over and 0xFF, alpha)
                val lab = oklab(r, g, b)
                val distance = (lab[0] - wanted[0]) * (lab[0] - wanted[0]) +
                    (lab[1] - wanted[1]) * (lab[1] - wanted[1]) +
                    (lab[2] - wanted[2]) * (lab[2] - wanted[2])
                val cost = if (previous == null) {
                    distance
                } else {
                    distance + CONTINUITY * (
                        (lab[0] - previous[0]) * (lab[0] - previous[0]) +
                            (lab[1] - previous[1]) * (lab[1] - previous[1]) +
                            (lab[2] - previous[2]) * (lab[2] - previous[2])
                        )
                }
                if (cost < bestDistance) {
                    bestDistance = cost
                    best = Paint(colour, alpha)
                }
            }
        }
        return best
    }

    /** How much a stripe is pulled towards the one before it, against its own colour. */
    private const val CONTINUITY = 2.0

    /** What a colour over another actually comes out as — the composite the eye will see. */
    fun composite(paint: Paint, over: Int): Int {
        val colour = nearest(paint.rgb)
        val alpha = Glyphs.alphaLevel(paint.alpha).toDouble() / Glyphs.ALPHA_LEVELS
        return (mix(colour shr 16 and 0xFF, over shr 16 and 0xFF, alpha) shl 16) or
            (mix(colour shr 8 and 0xFF, over shr 8 and 0xFF, alpha) shl 8) or
            mix(colour and 0xFF, over and 0xFF, alpha)
    }

    private fun mix(top: Int, bottom: Int, alpha: Double): Int =
        Math.round(top * alpha + bottom * (1.0 - alpha)).toInt().coerceIn(0, 255)

    private fun search(rgb: Int): Int {
        val target = oklab(rgb shr 16 and 0xFF, rgb shr 8 and 0xFF, rgb and 0xFF)
        var best = 0
        var bestDistance = Double.MAX_VALUE
        neighbours(rgb shr 16 and 0xFF, RED_STEPS).forEach { r ->
            neighbours(rgb shr 8 and 0xFF, GREEN_STEPS).forEach { g ->
                neighbours(rgb and 0xFF, BLUE_STEPS).forEach { b ->
                    val code = (r shl 7) or (g shl 3) or b
                    val shown = rgbOf(code)
                    val lab = oklab(shown shr 16 and 0xFF, shown shr 8 and 0xFF, shown and 0xFF)
                    val distance = (lab[0] - target[0]) * (lab[0] - target[0]) +
                        (lab[1] - target[1]) * (lab[1] - target[1]) +
                        (lab[2] - target[2]) * (lab[2] - target[2])
                    if (distance < bestDistance) {
                        bestDistance = distance
                        best = code
                    }
                }
            }
        }
        return best
    }

    /** The steps either side of a channel's value — the grid points worth trying. */
    private fun neighbours(value: Int, steps: Int): IntArray {
        val exact = value * steps / 255.0
        val low = Math.floor(exact).toInt().coerceIn(0, steps)
        val high = Math.ceil(exact).toInt().coerceIn(0, steps)
        return if (low == high) intArrayOf(low) else intArrayOf(low, high)
    }

    private fun oklab(r: Int, g: Int, b: Int): DoubleArray {
        val lr = linear(r)
        val lg = linear(g)
        val lb = linear(b)
        val l = Math.cbrt(0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb)
        val m = Math.cbrt(0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb)
        val s = Math.cbrt(0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb)
        return doubleArrayOf(
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
        )
    }

    private fun linear(channel: Int): Double {
        val value = channel / 255.0
        return if (value <= 0.04045) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4)
    }
}
