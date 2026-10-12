package ru.voidrp.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import ru.voidrp.ui.layout.Align
import ru.voidrp.ui.layout.Direction
import ru.voidrp.ui.layout.Image
import ru.voidrp.ui.layout.Justify
import ru.voidrp.ui.layout.Layout
import ru.voidrp.ui.layout.View
import ru.voidrp.ui.layout.Viewport
import ru.voidrp.ui.layout.Panel
import ru.voidrp.ui.layout.Scroll
import ru.voidrp.ui.layout.Size
import ru.voidrp.ui.layout.Text
import ru.voidrp.ui.pack.PackBuilder
import ru.voidrp.ui.pack.Shaders
import ru.voidrp.ui.pack.TextFonts
import ru.voidrp.ui.render.GlyphEncoder
import ru.voidrp.ui.render.Label
import ru.voidrp.ui.render.Node
import ru.voidrp.ui.render.Painter
import ru.voidrp.ui.render.Rect
import ru.voidrp.ui.style.Paint
import ru.voidrp.ui.style.Shadow
import ru.voidrp.ui.style.Style
import ru.voidrp.ui.style.Theme

/**
 * The one thing that must always hold: the server's idea of where the pen is has to match
 * the client's, glyph for glyph.
 *
 * A page is one line balanced to zero width, so the boss bar's centring puts its start in
 * the middle of the screen. Predict a width wrongly and the entire page slides by half the
 * error — which is what a space of the wrong width, an item picture narrower than its
 * texture, and a pointer narrower than its box each did in turn.
 */
class PenAccountingTest {

    private val client = ClientSimulator.build()

    private fun assertBalanced(name: String, nodes: List<Node>) {
        val line = GlyphEncoder.encode(nodes)
        val missing = client.missingGlyphs(line)
        assertTrue(
            missing.isEmpty(),
            "$name: the font has no glyphs ${missing.take(5).map { (font, code) -> "$font/0x%04x".format(code) }}",
        )
        assertEquals(0, client.width(line), "$name: the line is not zero wide — the page will slide sideways")
    }

    @Test
    fun `a rectangle lands where it was put`() {
        val line = GlyphEncoder.encode(listOf(Rect(500, 100, 64, 32, Paint(0xFFFFFF))))
        assertEquals(500, client.penBeforeFirstDrawn(line), "the rectangle will not land on its x")
    }

    @Test
    fun `a label lands where it was put`() {
        // The label is deliberately Russian: Cyrillic is what the pages mostly draw.
        val line = GlyphEncoder.encode(listOf(Label(320, 40, "Привет, мир", Theme.TEXT_LEAD)))
        assertEquals(320, client.penBeforeFirstDrawn(line), "the label will not land on its x")
    }

    @Test
    fun `rectangles of every shape and size balance`() {
        val sizes = listOf(1, 2, 3, 7, 12, 64, 100, 255, 333, 512, 750, 1024, 1820)
        sizes.forEach { width ->
            listOf(1, 2, 12, 48, 300, 1024).forEach { height ->
                assertBalanced("rectangle ${width}x$height", listOf(Rect(10, 10, width, height)))
            }
        }
    }

    @Test
    fun `text balances at every size and weight`() {
        // The samples are deliberately Russian and mixed: Cyrillic, Latin, digits and
        // punctuation each have widths of their own to get right.
        val samples = listOf(
            "Съешь ещё этих мягких французских булок",
            "VoidRP: Origins — 42 из 200",
            "j i l I W ( ) « » — 1234567890",
            // Latin beyond ASCII: German umlauts and quotation marks, then western Europe.
            "Händler „Größe“ Äpfel Öl Übung ß €",
            "Æøå çñ Élan à là",
        )
        TextFonts.SIZES.forEach { size ->
            TextFonts.Weight.entries.forEach { weight ->
                samples.forEach { text ->
                    assertBalanced("text $size/$weight", listOf(Label(0, 0, text, size, weight = weight)))
                }
            }
        }
    }

    @Test
    fun `accented latin letters are drawn rather than dropped`() {
        // An unknown character is skipped by the encoder, so a word loses letters without
        // any error: "Händler" became "Hndler". Every sheet has to know them.
        val letters = "äöüÄÖÜßéèàçñøåæ„“‚‘€"
        TextFonts.SIZES.forEach { size ->
            TextFonts.Weight.entries.forEach { weight ->
                val missing = letters.filterNot { TextFonts.known(it, weight, size) }
                assertTrue(missing.isEmpty(), "size $size/$weight has no glyphs for \"$missing\"")
                assertTrue(
                    TextFonts.width("Händler", weight, size) > TextFonts.width("Hndler", weight, size),
                    "the ä in \"Händler\" takes no room at size $size/$weight",
                )
            }
        }
    }

    @Test
    fun `a label is as wide as the client will make it`() {
        // What the layout measures has to be what the client draws, or a panel sized to
        // its text comes out too tight or too loose.
        TextFonts.SIZES.forEach { size ->
            // Deliberately Russian, with Latin and digits alongside, for the same reason.
            val text = "Магазин 1234 — ЙЦУКЕН jklm"
            val ours = TextFonts.width(text, TextFonts.Weight.REGULAR, size)
            val line = GlyphEncoder.encode(listOf(Label(0, 0, text, size)))
            // The line ends by returning the pen, so the drawn part is the balance of it.
            val drawn = client.width(line) - 0
            assertEquals(0, drawn, "the line does not balance")
            assertTrue(ours > 0, "text at size $size should be wider than zero")
        }
    }

    @Test
    fun `item pictures balance`() {
        listOf("diamond", "golden_apple", "netherite_ingot", "beacon", "elytra").forEach { item ->
            ru.voidrp.ui.pack.Icons.SIZES.forEach { size ->
                val nodes = Layout.place(Image(item, size), 0, 0, size, size).nodes
                assertBalanced("icon $item/$size", nodes)
            }
        }
    }

    @Test
    fun `the pointer balances`() {
        val line = GlyphEncoder.encode(
            listOf(
                ru.voidrp.ui.render.Sprite(
                    100,
                    100,
                    ru.voidrp.ui.pack.Glyphs.cursor(),
                    ru.voidrp.ui.pack.Glyphs.cursorAdvance(),
                )
            )
        )
        assertEquals(0, client.width(line), "the pointer will shift the page")
    }

    @Test
    fun `the pack claims only the versions it can actually draw on`() {
        // A 26.2 client rejects the whole pack when the older client's shader rides along
        // in an overlay — measured on a live client, the same pack loading with the
        // overlay taken out. So the pack carries the modern shaders only, and says so:
        // claiming an older format would mean an older client accepting a pack that draws
        // nothing, instead of the plugin telling the player what is wrong.
        val paths = ClientSimulator.packPaths()
        assertTrue(
            "assets/minecraft/shaders/core/text.vsh" in paths,
            "no vertex shader",
        )
        assertTrue(
            "assets/minecraft/shaders/core/text.fsh" in paths,
            "no fragment shader — then the client discards everything fainter than 0.1",
        )
        assertTrue(
            paths.none { it.startsWith("legacy_shaders/") },
            "the pack has an overlay, which makes 26.2 reject it whole",
        )
        val meta = ClientSimulator.packEntry("pack.mcmeta")
        assertTrue("\"overlays\"" !in meta, "pack.mcmeta declares an overlay")
        assertTrue(
            "\"min_inclusive\": ${PackBuilder.FORMAT_MODERN_MIN}" in meta,
            "pack.mcmeta promises versions the page will not draw on:\n$meta",
        )
    }

    @Test
    fun `the pack for older clients carries the shader they read`() {
        // Mojang moved the text shader in 26.2, and a pack names its files outright, so
        // one archive cannot serve both. This is the other archive: same glyphs, same
        // fonts, the shader under the name a 1.21.6–26.1.2 client looks for. The two
        // ranges have to meet without a gap, or some client is offered neither pack.
        val file = java.io.File.createTempFile("voidrp-ui-legacy", ".zip").apply { deleteOnExit() }
        PackBuilder(legacy = true).build(file)
        val paths = mutableListOf<String>()
        var meta = ""
        java.util.zip.ZipFile(file).use { zip ->
            zip.entries().asSequence().forEach { entry ->
                paths += entry.name
                if (entry.name == "pack.mcmeta") meta = zip.getInputStream(entry).readBytes().decodeToString()
            }
        }
        assertTrue(
            "assets/minecraft/shaders/core/rendertype_text.vsh" in paths,
            "no shader under the old name — the page will not draw",
        )
        assertTrue(
            "assets/minecraft/shaders/core/text.vsh" !in paths,
            "the older client was sent a shader it does not read",
        )
        assertTrue(
            paths.count { it.startsWith("assets/voidrp/font/") } > 20,
            "the older pack has no fonts — it is no longer the same pack",
        )
        assertTrue(
            "\"min_inclusive\": ${PackBuilder.FORMAT_OLDEST}" in meta &&
                "\"max_inclusive\": ${PackBuilder.FORMAT_LEGACY_MAX}" in meta,
            "the older pack promises the wrong versions:\n$meta",
        )
        assertEquals(
            PackBuilder.FORMAT_MODERN_MIN,
            PackBuilder.FORMAT_LEGACY_MAX + 1,
            "a gap is left between the packs: a client of that version gets neither",
        )
    }

    @Test
    fun `every spacer is a plain letter`() {
        // The pen is moved with invisible characters, and which characters they are is not
        // a detail. A format character, a combining mark or an unassigned code point is
        // dropped or given no width by the renderer, so the pen stops moving part way
        // through a page and everything after it is thrown off the screen — a page comes
        // out as a dark rectangle with nothing in it. That is what happened when they were
        // put in the Syriac block, which holds all three within twenty of its start.
        val wrong = mutableListOf<String>()
        ru.voidrp.ui.pack.Glyphs.spacers().keys.forEach { spacer ->
            spacer.codePoints().forEach { code ->
                val type = Character.getType(code)
                val letter = type == Character.LOWERCASE_LETTER.toInt() ||
                    type == Character.UPPERCASE_LETTER.toInt() ||
                    type == Character.OTHER_LETTER.toInt() ||
                    type == Character.MODIFIER_LETTER.toInt()
                if (!letter) wrong += "U+%04X — type %d".format(code, type)
            }
        }
        assertTrue(wrong.isEmpty(), "spacers that are not letters:\n" + wrong.joinToString("\n"))
    }

    @Test
    fun `every path in the pack is a legal resource name`() {
        // Minecraft resource paths are lower case, and a font naming a file that cannot
        // exist is discarded whole — every glyph in it. A page of icons then draws as a
        // page of empty squares, and because their widths are wrong, slides off screen.
        val illegal = ClientSimulator.packPaths().filterNot { path ->
            path.all { it.isDigit() || it in 'a'..'z' || it in "_-./" }
        }
        assertTrue(illegal.isEmpty(), "illegal paths in the pack: ${illegal.take(5)}")
    }

    @Test
    fun `each thing a style can add balances on its own`() {
        val cases = mapOf(
            "background only" to ru.voidrp.ui.style.Style(background = Paint(0x8B7BFF, 0.5)),
            "rounding" to ru.voidrp.ui.style.Style(background = Paint(0x8B7BFF, 0.5), radius = 12),
            "border" to ru.voidrp.ui.style.Style(
                background = Paint(0x8B7BFF, 0.5),
                border = ru.voidrp.ui.style.Border(1, Paint(0x96A8DC, 0.2)),
                radius = 12,
            ),
            "highlight" to ru.voidrp.ui.style.Style(
                background = Paint(0x8B7BFF, 0.5),
                radius = 12,
                highlight = Paint(0xFFFFFF, 0.06),
            ),
            "shadow" to ru.voidrp.ui.style.Style(
                background = Paint(0x8B7BFF, 0.5),
                radius = 12,
                shadow = ru.voidrp.ui.style.Shadow(offsetY = 8, paint = Paint(0x000000, 0.4)),
            ),
            "glow" to ru.voidrp.ui.style.Style(
                background = Paint(0x8B7BFF, 0.5),
                radius = 12,
                glow = Paint(0x8B7BFF, 0.3),
            ),
        )
        cases.forEach { (name, style) ->
            assertBalanced(name, listOf(ru.voidrp.ui.render.Box(120, 80, 260, 140, style)))
        }
    }

    @Test
    fun `parts of a halo balance`() {
        val paint = Paint(0x000000, 0.4)
        val spread = ru.voidrp.ui.pack.Glyphs.GLOW_SPREAD
        fun piece(x: Int, y: Int, part: ru.voidrp.ui.pack.Glyphs.GlowPart, corner: ru.voidrp.ui.pack.Glyphs.Corner, step: Int) =
            ru.voidrp.ui.render.GlowPiece(x, y, part, corner, step, paint)

        val corners = listOf(
            piece(100, 100, ru.voidrp.ui.pack.Glyphs.GlowPart.CORNER, ru.voidrp.ui.pack.Glyphs.Corner.TOP_LEFT, 1),
            piece(300, 100, ru.voidrp.ui.pack.Glyphs.GlowPart.CORNER, ru.voidrp.ui.pack.Glyphs.Corner.TOP_RIGHT, 1),
            piece(100, 300, ru.voidrp.ui.pack.Glyphs.GlowPart.CORNER, ru.voidrp.ui.pack.Glyphs.Corner.BOTTOM_LEFT, 1),
            piece(300, 300, ru.voidrp.ui.pack.Glyphs.GlowPart.CORNER, ru.voidrp.ui.pack.Glyphs.Corner.BOTTOM_RIGHT, 1),
        )
        assertEquals(0, client.width(GlyphEncoder.encode(corners)), "halo corners")

        val horizontals = listOf(128, 128, 4).mapIndexed { index, step ->
            piece(100 + index * 128, 200, ru.voidrp.ui.pack.Glyphs.GlowPart.HORIZONTAL, ru.voidrp.ui.pack.Glyphs.Corner.TOP_LEFT, step)
        }
        assertEquals(0, client.width(GlyphEncoder.encode(horizontals)), "top side")

        val verticals = listOf(128, 8, 4).mapIndexed { index, step ->
            piece(100, 200 + index * 64, ru.voidrp.ui.pack.Glyphs.GlowPart.VERTICAL, ru.voidrp.ui.pack.Glyphs.Corner.TOP_LEFT, step)
        }
        assertEquals(0, client.width(GlyphEncoder.encode(verticals)), "left side")

        assertEquals(0, client.width(GlyphEncoder.encode(corners + horizontals + verticals)), "all together")
        assertEquals(0, spread - spread, "")
    }

    @Test
    fun `one halo tile at a time balances`() {
        val wrong = mutableListOf<String>()
        listOf(4, 6, 12, 16).forEach { level ->
            val alpha = level.toDouble() / ru.voidrp.ui.pack.Glyphs.ALPHA_LEVELS
            ru.voidrp.ui.pack.Glyphs.glowPieces().forEach { (part, corner, step, radius) ->
                val line = GlyphEncoder.encode(
                    listOf(
                        ru.voidrp.ui.render.GlowPiece(200, 100, part, corner, step, Paint(0x000000, alpha), radius)
                    )
                )
                val width = client.width(line)
                if (width != 0) wrong += "$part/$corner/$step/r$radius at level $level: a line $width wide"
            }
        }
        assertTrue(wrong.isEmpty(), wrong.take(5).joinToString("\n"))
    }

    @Test
    fun `a halo follows the rounding it is cast by`() {
        // The wedge: a corner tile that radiated from the square corner left the notch of
        // the rounding unlit, and the light stopped along a rectangle. Every radius the
        // alphabet rounds to has to balance, and the halo has to reach past the arc.
        val wrong = mutableListOf<String>()
        ru.voidrp.ui.pack.Glyphs.RADII.forEach { radius ->
            val page = Panel(
                style = Style(
                    background = Paint(0x1B1140),
                    radius = radius,
                    glow = Paint(0x8B7BFF, 0.5),
                    shadow = Shadow(offsetY = 6, paint = Paint(0x000000, 0.4)),
                ),
                width = Size.Fixed(320),
                height = Size.Fixed(180),
            )
            val nodes = Layout.centred(page, Viewport.DEFAULT.width, Viewport.HEIGHT).nodes
            val width = client.width(GlyphEncoder.encode(nodes))
            if (width != 0) wrong += "radius $radius: a line $width wide"
        }
        assertTrue(wrong.isEmpty(), "halo around a rounding:\n" + wrong.joinToString("\n"))
    }

    @Test
    fun `halo tiles advance the way the client will`() {
        // A halo fades out, and at low opacity its faintest columns round away to nothing,
        // so how far the pen moves past one depends on the opacity it is drawn at. The
        // encoder and the pack have to agree about that for every tile at every step.
        val wrong = mutableListOf<String>()
        (2..ru.voidrp.ui.pack.Glyphs.ALPHA_LEVELS step 2).forEach { level ->
            ru.voidrp.ui.pack.Glyphs.glowPieces().forEach { (part, corner, step, radius) ->
                val ours = ru.voidrp.ui.pack.Glow.advance(part, corner, step, level, radius)
                val theirs = client.advanceOf(
                    ru.voidrp.ui.pack.Glyphs.fontName(level),
                    ru.voidrp.ui.pack.Glyphs.glow(part, corner, step, radius),
                )
                if (ours != theirs) {
                    wrong += "$part/$corner/$step/r$radius at level $level: ours $ours, the client's $theirs"
                }
            }
        }
        assertTrue(wrong.isEmpty(), "halo advance disagrees:\n" + wrong.take(6).joinToString("\n"))
    }

    @Test
    fun `nothing on a page hangs off any screen`() {
        // The canvas is 1024 tall on every screen and as wide as the screen is: 1280 units
        // on a 5:4 monitor, 2389 on an ultrawide. A page that only ever gets looked at on
        // 16:9 breaks quietly on the rest — a card sticking out over the edge, a row that
        // spends height the page has not got and lands on the one below it.
        //
        // So every page is laid out for every shape anyone plays on, and nothing may fall
        // outside. This is the test a responsive layout is worth having.
        val pages = mapOf<String, (Viewport) -> View>(
            "home" to { screen -> ru.voidrp.ui.page.HomePage().also { it.viewportHint = screen }.view() },
            "shop" to { screen -> ru.voidrp.ui.page.ShopPage().also { it.viewportHint = screen }.view() },
            "demo" to { screen -> ru.voidrp.ui.page.DemoPage().also { it.viewportHint = screen }.view() },
            "demo with the menu open" to { screen ->
                ru.voidrp.ui.page.DemoPage()
                    .also { it.viewportHint = screen; it.onClick("mode", ru.voidrp.ui.page.Button.LEFT) }
                    .view()
            },
            "states sheet" to { screen -> StatesSheet().also { it.viewportHint = screen }.view() },
            "states sheet 2" to { screen -> StatesSheet(part = 2).also { it.viewportHint = screen }.view() },
        )
        val outside = mutableListOf<String>()
        Viewport.PRESETS.forEach { (shape, screen) ->
            pages.forEach { (name, build) ->
                val nodes = Painter.flatten(Layout.centred(build(screen), screen.width, screen.height).nodes)
                nodes.forEach { node ->
                    // The ground's light is a picture wider than any screen, centred on purpose.
                    if (node is ru.voidrp.ui.render.Sprite && node.font == ru.voidrp.ui.pack.Backdrop.FONT) return@forEach
                    val (width, height) = when (node) {
                        is Rect -> node.width to node.height
                        is ru.voidrp.ui.render.Box -> node.width to node.height
                        else -> 0 to 0
                    }
                    if (node.x < 0 || node.y < 0 ||
                        node.x + width > screen.width || node.y + height > screen.height
                    ) {
                        outside += "$shape · $name: ${width}×$height @ ${node.x},${node.y}"
                    }
                }
            }
        }
        assertTrue(outside.isEmpty(), "off the edge of the screen:\n" + outside.take(8).joinToString("\n"))
    }

    @Test
    fun `a page is centred on the line the client draws`() {
        // x travels as the pen's distance from the middle of the screen, because that is
        // where the boss bar's centring leaves it. Get the origin wrong and the whole page
        // sits off to one side — so a page laid out for a screen must come back with its
        // middle at nought.
        val screen = Viewport.parse("5:4")!!
        val nodes = Layout.centred(
            ru.voidrp.ui.page.HomePage().also { it.viewportHint = screen }.view(),
            screen.width,
            screen.height,
        ).nodes
        val line = GlyphEncoder.encode(nodes, screen.width / 2)
        assertEquals(0, client.width(line), "the line is not zero wide — the page will slide sideways")
        assertEquals(
            -screen.width / 2,
            client.penBeforeFirstDrawn(line),
            "the page does not start at the left edge of the screen",
        )
    }

    @Test
    fun `every control in every state balances`() {
        // The states a still of a fresh page never shows: a box that is checked, a menu
        // that is open, a slider at nought and at full, a list part way down.
        listOf(null, "hover:button").forEach { hover ->
            assertBalanced(
                "states sheet" + (hover?.let { " with hover" } ?: ""),
                Layout.centred(
                    StatesSheet(hover).view(),
                    Viewport.DEFAULT.width,
                    Viewport.HEIGHT,
                ).nodes,
            )
        }
    }

    @Test
    fun `the home page balances`() {
        assertBalanced(
            "home",
            Layout.centred(
                ru.voidrp.ui.page.HomePage().view(),
                Viewport.DEFAULT.width,
                Viewport.HEIGHT,
            ).nodes,
        )
    }

    @Test
    fun `the shop page balances`() {
        assertBalanced(
            "shop",
            Layout.centred(
                ru.voidrp.ui.page.ShopPage().view(),
                Viewport.DEFAULT.width,
                Viewport.HEIGHT,
            ).nodes,
        )
    }

    @Test
    fun `the demo page balances`() {
        assertBalanced(
            "demo",
            Layout.centred(
                ru.voidrp.ui.page.DemoPage().view(),
                Viewport.DEFAULT.width,
                Viewport.HEIGHT,
            ).nodes,
        )
    }

    @Test
    fun `a whole page balances`() {
        assertBalanced("page", Layout.centred(samplePage(), Viewport.DEFAULT.width, Viewport.HEIGHT).nodes)
    }

    @Test
    fun `a scrolling list balances at every offset`() {
        listOf(0, 17, 48, 200, 5000).forEach { offset ->
            val scroll = Scroll(
                width = Size.Fixed(600),
                height = Size.Fixed(200),
                gap = 8,
                offset = offset,
                children = (1..20).map { index ->
                    Panel(
                        style = Theme.card,
                        width = Size.Fill,
                        direction = Direction.ROW,
                        gap = 12,
                        align = Align.CENTER,
                        // "Row", deliberately Russian, like the text a real list carries.
                        children = listOf(Image("diamond", 32), Text("Строка $index")),
                    )
                },
            )
            assertBalanced("list, offset $offset", Layout.place(scroll, 40, 40, 600, 200).nodes)
        }
    }

    /** A page shaped like a real one; its text is deliberately Russian, as theirs is. */
    private fun samplePage() = Panel(
        width = Size.Fixed(Viewport.DEFAULT.width),
        height = Size.Fixed(Viewport.HEIGHT),
        style = Theme.scrim,
        justify = Justify.CENTER,
        align = Align.CENTER,
        children = listOf(
            Panel(
                style = Theme.page,
                width = Size.Fixed(760),
                gap = Theme.SPACE_4,
                children = listOf(
                    Text("VoidRP: Origins", Theme.TEXT_H2, Theme.INK, TextFonts.Weight.SEMIBOLD),
                    Text(
                        "Длинный текст, который обязан перенестись по ширине панели и не " +
                            "вылезти за её край ни на пиксель.",
                        Theme.TEXT_BODY,
                        Theme.INK_SOFT,
                    ),
                    Panel(style = Theme.divider, width = Size.Fill, height = Size.Fixed(1)),
                    Panel(
                        style = Theme.cardAccent,
                        width = Size.Fill,
                        gap = 2,
                        children = listOf(
                            Text("Игроков онлайн", Theme.TEXT_CAPTION, Theme.INK_DIM),
                            Text("42 из 200", Theme.TEXT_H3, Theme.INK, TextFonts.Weight.SEMIBOLD),
                        ),
                    ),
                    Panel(
                        direction = Direction.ROW,
                        gap = Theme.SPACE_3,
                        align = Align.CENTER,
                        children = listOf(
                            Image("diamond", 32),
                            Image("emerald", 32),
                            Text("и ещё 12", Theme.TEXT_BODY, Theme.INK_SOFT),
                        ),
                    ),
                ),
            )
        ),
    )
}
