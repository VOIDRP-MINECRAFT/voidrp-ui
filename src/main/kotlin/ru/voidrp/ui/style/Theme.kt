package ru.voidrp.ui.style

import org.bukkit.configuration.ConfigurationSection
import ru.voidrp.ui.pack.TextFonts

/**
 * The design tokens of the VoidRP look, so an in-game page and the website are recognisably
 * the same product: a very dark blue-black ground, cool off-white text, violet as the one
 * accent that carries emphasis, and a radius scale small enough to read at Minecraft's GUI
 * scale. The values mirror the site's own stylesheet.
 *
 * Every one of them can be overridden in `theme.yml`, because a plugin meant for other
 * people's servers cannot insist on someone else's brand colours. Change a colour and the
 * styles built from it change with it — [reload] rebuilds them.
 */
object Theme {

    // Ground and ink
    var BG = 0x05060D
    var SURFACE = 0x0F1526
    var INK = 0xEAF0FF
    var INK_SOFT = 0xAEB9D6
    var INK_DIM = 0x6B779A

    /** The cool grey every hairline and separator is tinted with. */
    var LINE = 0x96A8DC

    // Accents
    var VIOLET = 0x8B7BFF
    var VIOLET_SOFT = 0xA78BFA
    var FUCHSIA = 0xD946EF
    var GREEN = 0x34D399
    var GOLD = 0xFBBF24
    var RED = 0xFB7185

    /** Where the accent's gradient runs to: the deeper violet of the site's buttons. */
    var VIOLET_DEEP = 0x6D5DFC

    /** The far end of a primary button, a step towards purple. */
    var PURPLE = 0xA855F7

    /** Where gold runs to: a coin's darker side. */
    var AMBER = 0xF59E0B

    /** A page title's gradient: near-white into the soft violet. */
    var TITLE_FROM = 0xF4F7FF
    var TITLE_TO = 0xA78BFA

    /** Letter-spacing for the small uppercase labels the site puts above everything. */
    var TRACKING = 2

    // Type scale, in canvas units — the same numbers the site's stylesheet uses
    /** For labels that have to fit a narrow tile, where a caption would be cut short. */
    var TEXT_MICRO = 10
    var TEXT_CAPTION = 12
    var TEXT_BODY = 14
    var TEXT_LEAD = 16
    var TEXT_H3 = 20
    var TEXT_H2 = 28
    var TEXT_H1 = 40

    // Radius scale
    var R_SM = 8
    var R_MD = 12
    var R_LG = 16
    var R_XL = 20

    // Spacing scale, in canvas units
    var SPACE_1 = 4
    var SPACE_2 = 8
    var SPACE_3 = 12
    var SPACE_4 = 16
    var SPACE_5 = 20
    var SPACE_6 = 24
    var SPACE_8 = 32

    /**
     * The styles and surfaces that depend on which colours the client can draw: once for the
     * first engine's ten-bit grid, once for engine v2's grid and exact theme colours (see
     * [Palette.extras]). Which one a page gets is which engine it is being drawn for — a page
     * is built inside [Palette.extended] for a player on engine v2, and every property below
     * answers from that set.
     */
    private class Surfaces {
        var scrim: Style = Style()
        var page: Style = Style()
        var card: Style = Style()
        var cardAccent: Style = Style()
        var cardSelected: Style = Style()
        var buttonPrimary: Style = Style()
        var buttonGhost: Style = Style()
        var menu: Style = Style()
        var chip: Style = Style()
        var chipAccent: Style = Style()
        var divider: Style = Style()
        var glass: Style = Style()
        var well: Style = Style()
        var tab: Style = Style()
        var tabActive: Style = Style()
        var tabs: Style = Style()
        var rail: Style = Style()
        var railActive: Style = Style()
        var logo: Style = Style()
        var kbd: Style = Style()
        var count: Style = Style()
        var field: Style = Style()
        var fieldFocus: Style = Style()
        var accentWash: Gradient = Gradient(Paint(VIOLET, 0.26), Paint(VIOLET, 0.12))
        var accentBar: Fill = Paint(VIOLET, 0.95)
        var groundFill: Paint = Paint(0x000000)
        var pageFill: Paint = Paint(0x000000)
        var cardFill: Paint = Paint(0x000000)
        var tileFill: Paint = Paint(0x000000)
        var onGround: Int = 0x000000
        var onPage: Int = 0x000000
        var onCard: Int = 0x000000
    }

    private val grid = Surfaces()
    private val exact = Surfaces()
    private val surfaces: Surfaces get() = if (Palette.isExtended) exact else grid

    /** The dimmed backdrop a full-screen page sits on. */
    var scrim: Style
        get() = surfaces.scrim
        set(value) { surfaces.scrim = value }

    /** The main surface of a page: a large, nearly opaque sheet. */
    var page: Style
        get() = surfaces.page
        set(value) { surfaces.page = value }

    /**
     * A panel inside a page — what the site calls a card.
     *
     * Surfaces are built the way the site builds them: a pale tint at low opacity over a
     * dark ground, not a dark colour of their own. That is also what survives the trip —
     * a colour travels in ten bits, so near-black tones all collapse into the same black,
     * while opacity is exact.
     */
    var card: Style
        get() = surfaces.card
        set(value) { surfaces.card = value }

    /** A card that is the one thing on the screen worth looking at. */
    var cardAccent: Style
        get() = surfaces.cardAccent
        set(value) { surfaces.cardAccent = value }

    /** A card that is chosen, or is the current one: a violet edge, tint and halo. */
    var cardSelected: Style
        get() = surfaces.cardSelected
        set(value) { surfaces.cardSelected = value }

    var buttonPrimary: Style
        get() = surfaces.buttonPrimary
        set(value) { surfaces.buttonPrimary = value }
    var buttonGhost: Style
        get() = surfaces.buttonGhost
        set(value) { surfaces.buttonGhost = value }

    /** A pill: the little tag the site marks a version or a mode with. */
    /**
     * What a menu standing over the page is made of.
     *
     * Every other surface here is a tint at some opacity over a surface whose colour is
     * known, which is how a dark interface gets colours the palette cannot name. A menu
     * does not know what it will be standing on — that is the point of it — so this one is
     * opaque: the nearest colour the palette has, at full strength.
     */
    var menu: Style
        get() = surfaces.menu
        set(value) { surfaces.menu = value }

    var chip: Style
        get() = surfaces.chip
        set(value) { surfaces.chip = value }

    /** The same, in the accent colour, for the one thing that matters on a card. */
    var chipAccent: Style
        get() = surfaces.chipAccent
        set(value) { surfaces.chipAccent = value }

    /** A hairline separator: a one-pixel box with nothing but a background. */
    var divider: Style
        get() = surfaces.divider
        set(value) { surfaces.divider = value }

    /** The wash the site puts behind anything it wants looked at. Small things only. */
    var accentWash: Gradient
        get() = surfaces.accentWash
        set(value) { surfaces.accentWash = value }

    /**
     * The accent itself: a filled bar or a primary button.
     *
     * Flat, on purpose. The site has a violet-to-fuchsia ramp here, and it is the one thing
     * that does not survive the trip — ten bits of colour leave three or four steps between
     * those two, and on a bar twelve pixels tall the stripes read as a comb.
     */
    var accentBar: Fill
        get() = surfaces.accentBar
        set(value) { surfaces.accentBar = value }

    /** A panel of the premium GUI: a dark tint the light shows through, a lit top line and a deep shadow. */
    var glass: Style
        get() = surfaces.glass
        set(value) { surfaces.glass = value }

    /** A recessed square an item sits in: darker than the card, with a soft glow under the picture. */
    var well: Style
        get() = surfaces.well
        set(value) { surfaces.well = value }

    /** A tab in a segmented control, not chosen. */
    var tab: Style
        get() = surfaces.tab
        set(value) { surfaces.tab = value }

    /** The chosen tab: the accent's gradient, lit. */
    var tabActive: Style
        get() = surfaces.tabActive
        set(value) { surfaces.tabActive = value }

    /** The tray a segmented control's tabs sit in. */
    var tabs: Style
        get() = surfaces.tabs
        set(value) { surfaces.tabs = value }

    /** A button on the left rail of sections. */
    var rail: Style
        get() = surfaces.rail
        set(value) { surfaces.rail = value }

    /** The section the page is on. */
    var railActive: Style
        get() = surfaces.railActive
        set(value) { surfaces.railActive = value }

    /** The square the brand mark sits in at the top of the rail. */
    var logo: Style
        get() = surfaces.logo
        set(value) { surfaces.logo = value }

    /** A key, for the hints along the bottom: `Esc`, `1–8`. */
    var kbd: Style
        get() = surfaces.kbd
        set(value) { surfaces.kbd = value }

    /** A count in the corner of a tile: ×74, in the pixel face. */
    var count: Style
        get() = surfaces.count
        set(value) { surfaces.count = value }

    /** A text field, a number field, a stepper's middle. */
    var field: Style
        get() = surfaces.field
        set(value) { surfaces.field = value }

    /** A field being typed into. */
    var fieldFocus: Style
        get() = surfaces.fieldFocus
        set(value) { surfaces.fieldFocus = value }

    init {
        rebuild()
    }

    /** Reads whatever `theme.yml` overrides and builds the styles from it. */
    fun reload(section: ConfigurationSection?) {
        section?.let { config ->
            BG = colour(config, "bg", BG)
            SURFACE = colour(config, "surface", SURFACE)
            INK = colour(config, "ink", INK)
            INK_SOFT = colour(config, "ink-soft", INK_SOFT)
            INK_DIM = colour(config, "ink-dim", INK_DIM)
            LINE = colour(config, "line", LINE)
            VIOLET = colour(config, "accent", VIOLET)
            VIOLET_SOFT = colour(config, "accent-soft", VIOLET_SOFT)
            FUCHSIA = colour(config, "accent-second", FUCHSIA)
            GREEN = colour(config, "green", GREEN)
            GOLD = colour(config, "gold", GOLD)
            RED = colour(config, "red", RED)
            VIOLET_DEEP = colour(config, "violet-deep", VIOLET_DEEP)
            PURPLE = colour(config, "purple", PURPLE)
            AMBER = colour(config, "amber", AMBER)
            TITLE_FROM = colour(config, "title-from", TITLE_FROM)
            TITLE_TO = colour(config, "title-to", TITLE_TO)

            TRACKING = config.getInt("tracking", TRACKING)
            TEXT_MICRO = config.getInt("text.micro", TEXT_MICRO)
            TEXT_CAPTION = config.getInt("text.caption", TEXT_CAPTION)
            TEXT_BODY = config.getInt("text.body", TEXT_BODY)
            TEXT_LEAD = config.getInt("text.lead", TEXT_LEAD)
            TEXT_H3 = config.getInt("text.h3", TEXT_H3)
            TEXT_H2 = config.getInt("text.h2", TEXT_H2)
            TEXT_H1 = config.getInt("text.h1", TEXT_H1)

            R_SM = config.getInt("radius.sm", R_SM)
            R_MD = config.getInt("radius.md", R_MD)
            R_LG = config.getInt("radius.lg", R_LG)
            R_XL = config.getInt("radius.xl", R_XL)
        }
        rebuild()
    }

    /**
     * Whether this theme is a dark one, worked out from the page's own colour.
     *
     * A few things have to know: a surface above another is lighter on a dark theme and
     * lighter still — towards white — on a light one, and the lit top edge that gives a
     * dark card its depth is simply invisible on a pale one.
     */
    val isDark: Boolean get() = luminance(SURFACE) < 0.5

    private fun luminance(rgb: Int): Double {
        val r = ((rgb shr 16) and 0xFF) / 255.0
        val g = ((rgb shr 8) and 0xFF) / 255.0
        val b = (rgb and 0xFF) / 255.0
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /**
     * A surface a little above the one under it, the way a stylesheet mixes two colours.
     *
     * On a dark theme every surface is [SURFACE] carried some of the way towards [LINE],
     * the cool grey the hairlines are tinted with. On a light one it goes towards white
     * instead: a card on a pale page is paler still, and carrying it towards the line
     * colour would make it a shade of grey — the wrong direction entirely.
     */
    private fun lift(amount: Double): Int {
        val target = if (isDark) LINE else 0xFFFFFF
        fun channel(shift: Int): Int {
            val from = (SURFACE shr shift) and 0xFF
            val to = (target shr shift) and 0xFF
            return Math.round(from + (to - from) * amount).toInt().coerceIn(0, 255)
        }
        return (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /** The lit top edge of a card. It says "depth" on a dark theme and nothing on a light one. */
    private fun topLight(alpha: Double): Paint? =
        if (isDark) Paint(0xFFFFFF, alpha) else null

    /**
     * The surfaces the theme derives, for a page that builds a panel of its own.
     *
     * A page that names its own colours outright stops being themeable — it stays dark on
     * a light theme and unreadable on any theme but the one it was written against. These
     * are the same fills the built-in styles are made of: the ground the page stands on,
     * the page, a card on it, a tile in the card, and what each one actually comes out as
     * once it is composited, for [Palette.express] over it.
     */
    var groundFill: Paint
        get() = surfaces.groundFill
        private set(value) { surfaces.groundFill = value }
    var pageFill: Paint
        get() = surfaces.pageFill
        private set(value) { surfaces.pageFill = value }
    var cardFill: Paint
        get() = surfaces.cardFill
        private set(value) { surfaces.cardFill = value }
    var tileFill: Paint
        get() = surfaces.tileFill
        private set(value) { surfaces.tileFill = value }

    /** What the ground, the page and a card come out as — pass these as `over`. */
    var onGround: Int
        get() = surfaces.onGround
        private set(value) { surfaces.onGround = value }
    var onPage: Int
        get() = surfaces.onPage
        private set(value) { surfaces.onPage = value }
    var onCard: Int
        get() = surfaces.onCard
        private set(value) { surfaces.onCard = value }

    private fun rebuild() {
        // Engine v2 carries the theme's own colours: they are made before its surfaces are.
        Palette.build(listOf(BG, SURFACE, INK, INK_SOFT, INK_DIM, LINE, VIOLET, VIOLET_SOFT, FUCHSIA, GREEN, GOLD, RED, VIOLET_DEEP, PURPLE, AMBER, TITLE_FROM, TITLE_TO, 0xC4B5FD, 0xFDE68A, lift(0.06), lift(0.10), lift(0.12)))
        // The gradients the theme's own styles use go on the graphics card under engine v2.
        Gradients.reset()
        Gradients.register(Paint(VIOLET), Paint(VIOLET_DEEP))
        Gradients.register(Paint(VIOLET), Paint(FUCHSIA))
        Gradients.register(Paint(VIOLET), Paint(PURPLE))
        Gradients.register(Paint(LINE, 0.2), Paint(LINE, 0.0))
        Gradients.register(Paint(GOLD, 0.14), Paint(GOLD, 0.03))
        Gradients.register(Paint(VIOLET, 0.20), Paint(VIOLET, 0.05))
        Gradients.register(Paint(VIOLET, 0.26), Paint(VIOLET, 0.12))
        Gradients.register(Paint(GOLD), Paint(AMBER))
        Gradients.register(Paint(VIOLET, 0.16), Paint(VIOLET, 0.06))
        Palette.extended(false) { rebuildSurfaces() }
        Palette.extended(true) { rebuildSurfaces() }
    }

    private fun rebuildSurfaces() {
        // Every surface stands on the one below it, so the chain is built from the bottom:
        // black hides the world, a tint over it makes the ground the theme's own colour,
        // and each surface above is expressed against what the one below actually came out
        // as. A colour named outright does not survive the trip through ten bits; a colour
        // and an opacity chosen together land on it.
        val ground = Palette.express(BG, 0x000000)
        scrim = Style(background = Paint(0x000000, 0.93), overlay = ground)

        val onGround = Palette.composite(ground, 0x000000)
        val pageFill = Palette.express(SURFACE, onGround)
        val onPage = Palette.composite(pageFill, onGround)
        val cardFill = Palette.express(lift(0.06), onPage)
        val onCard = Palette.composite(cardFill, onPage)
        val tileFill = Palette.express(lift(0.12), onCard)

        this.groundFill = ground
        this.pageFill = pageFill
        this.cardFill = cardFill
        this.tileFill = tileFill
        this.onGround = onGround
        this.onPage = onPage
        this.onCard = onCard

        page = Style(
            background = pageFill,
            border = Border(1, Paint(LINE, 0.16)),
            radius = R_XL,
            padding = Insets.all(SPACE_6),
            shadow = Shadow(offsetY = 18, paint = Paint(0x000000, 0.6)),
            highlight = topLight(0.07),
            textColour = INK,
            textSize = TEXT_BODY,
        )

        card = Style(
            background = cardFill,
            border = Border(1, Paint(LINE, 0.14)),
            radius = R_MD,
            padding = Insets.all(SPACE_4),
            highlight = topLight(0.05),
            textColour = INK,
            textSize = TEXT_BODY,
        )

        cardAccent = card.copy(
            background = Paint(VIOLET, 0.18),
            border = Border(1, Paint(VIOLET, 0.45)),
        )

        cardSelected = card.copy(
            background = Paint(VIOLET, 0.12),
            border = Border(1, Paint(VIOLET, 0.55)),
            glow = Paint(VIOLET, 0.3),
        )

        buttonPrimary = Style(
            // The site's `linear-gradient(135deg, violet, deep violet)`, lit along the top.
            background = Gradient(Paint(VIOLET), Paint(VIOLET_DEEP), GradientDirection.HORIZONTAL),
            glow = Paint(VIOLET, 0.42),
            highlight = Paint(0xFFFFFF, 0.24),
            radius = 14,
            // Forty-two units tall, as the site's buttons are — measured off it.
            padding = Insets.symmetric(14, 18),
            // Plain white on the accent. Dark ink on a violet button reads as switched
            // off, and the theme's ink is a blue-white that shows against a bright violet.
            textColour = 0xFFFFFF,
            textSize = TEXT_BODY,
            textWeight = TextFonts.Weight.BOLD,
        )

        buttonGhost = Style(
            background = tileFill,
            border = Border(1, Paint(LINE, 0.22)),
            radius = 12,
            padding = Insets.symmetric(14, 18),
            textColour = INK_SOFT,
            textSize = TEXT_BODY,
        )

        menu = Style(
            background = Paint(Palette.nearest(lift(0.10)), 1.0),
            border = Border(1, Paint(LINE, 0.22)),
            radius = R_MD,
            padding = Insets.all(4),
            shadow = Shadow(offsetY = 6, paint = Paint(0x000000, 0.5)),
            textColour = INK,
            textSize = TEXT_BODY,
        )

        chip = Style(
            background = Paint(LINE, 0.1),
            border = Border(1, Paint(LINE, 0.16)),
            radius = R_SM,
            padding = Insets.symmetric(4, SPACE_2),
            textColour = INK_SOFT,
            textSize = TEXT_CAPTION,
            textWeight = TextFonts.Weight.SEMIBOLD,
        )

        chipAccent = chip.copy(
            background = Paint(VIOLET, 0.14),
            border = Border(1, Paint(VIOLET, 0.4)),
            textColour = 0xC4B5FD,
        )

        divider = Style(background = Paint(LINE, 0.18))

        // The premium GUI's own pieces (the site's gui-premium.css).
        glass = Style(
            background = cardFill,
            border = Border(1, Paint(LINE, 0.14)),
            radius = R_LG,
            padding = Insets.all(SPACE_5),
            shadow = Shadow(offsetY = 14, paint = Paint(0x000000, 0.55)),
            highlight = topLight(0.06),
            textColour = INK,
            textSize = TEXT_BODY,
        )
        well = Style(
            background = Paint(Palette.nearest(mixRgb(BG, 0x000000, 0.25)), 0.75),
            border = Border(1, Paint(LINE, 0.11)),
            radius = 14,
            glow = Paint(VIOLET, 0.16),
        )
        tabs = Style(
            background = cardFill,
            border = Border(1, Paint(LINE, 0.14)),
            radius = 14,
            padding = Insets.all(4),
        )
        tab = Style(
            radius = 10,
            padding = Insets.symmetric(11, 18),
            textColour = INK_SOFT,
            textSize = TEXT_BODY,
            textWeight = TextFonts.Weight.SEMIBOLD,
        )
        tabActive = tab.copy(
            background = Gradient(Paint(VIOLET), Paint(VIOLET_DEEP), GradientDirection.HORIZONTAL),
            glow = Paint(VIOLET, 0.40),
            highlight = Paint(0xFFFFFF, 0.22),
            textColour = 0xFFFFFF,
            textWeight = TextFonts.Weight.BOLD,
        )
        rail = Style(radius = 12, padding = Insets.all(11))
        railActive = rail.copy(
            background = Gradient(Paint(VIOLET), Paint(VIOLET_DEEP), GradientDirection.HORIZONTAL),
            glow = Paint(VIOLET, 0.48),
            highlight = Paint(0xFFFFFF, 0.24),
        )
        logo = Style(
            background = Gradient(Paint(VIOLET), Paint(FUCHSIA), GradientDirection.HORIZONTAL),
            glow = Paint(VIOLET, 0.5),
            radius = 13,
            padding = Insets.all(11),
        )
        kbd = Style(
            background = Paint(LINE, 0.10),
            border = Border(1, Paint(LINE, 0.2)),
            radius = 6,
            padding = Insets.symmetric(2, 7),
            textColour = INK_SOFT,
            textSize = TEXT_MICRO,
            textWeight = TextFonts.Weight.MONO,
        )
        count = Style(
            background = Paint(LINE, 0.10),
            border = Border(1, Paint(LINE, 0.15)),
            radius = 7,
            padding = Insets.symmetric(3, 7),
            textColour = INK_SOFT,
            // The pixel face's first crisp size; its capitals stand as tall as a caption's.
            textSize = 16,
            textWeight = TextFonts.Weight.PIXEL,
        )
        field = Style(
            background = Paint(Palette.nearest(mixRgb(BG, 0x000000, 0.25)), 0.8),
            border = Border(1, Paint(LINE, 0.2)),
            radius = 11,
            padding = Insets.symmetric(12, 14),
            textColour = INK,
            textSize = TEXT_LEAD,
        )
        fieldFocus = field.copy(
            border = Border(1, Paint(VIOLET, 0.6)),
            glow = Paint(VIOLET, 0.22),
        )
        accentWash = Gradient(Paint(VIOLET, 0.26), Paint(VIOLET, 0.12))
        accentBar = Paint(VIOLET, 0.95)
    }

    private fun mixRgb(a: Int, b: Int, t: Double): Int {
        fun ch(shift: Int) = Math.round((a shr shift and 0xFF) + ((b shr shift and 0xFF) - (a shr shift and 0xFF)) * t).toInt()
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** `#8b7bff`, `8b7bff` or a plain number — whichever the server owner typed. */
    private fun colour(config: ConfigurationSection, key: String, fallback: Int): Int {
        val raw = config.getString(key)?.trim()?.removePrefix("#") ?: return fallback
        return raw.toIntOrNull(16) ?: fallback
    }
}
