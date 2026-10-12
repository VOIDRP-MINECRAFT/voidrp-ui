package ru.voidrp.ui.page

import org.bukkit.entity.Player
import ru.voidrp.ui.layout.Layout
import ru.voidrp.ui.layout.View
import ru.voidrp.ui.style.Paint

/** Which mouse button the player used. */
enum class Button { LEFT, RIGHT }

/**
 * What [Page.prompt] hands back. An interface of this library's own rather than a Kotlin
 * function type, so a call from another plugin carries no Kotlin class across: on a server
 * where some third plugin packs its own unrelocated Kotlin, a plugin built against this one
 * can resolve `Function1` from that copy, and the call fails with a LinkageError. A lambda
 * still fits: `prompt(title, label) { text -> … }`.
 */
fun interface Answer {
    fun take(text: String)
}

/**
 * A screen.
 *
 * A page says what it looks like right now, given whatever state it holds, and the runtime
 * draws that. When the state changes the page calls [refresh] and says so again — there is
 * no separate step where the interface is updated by hand, which is what keeps a page and
 * its data from drifting apart.
 *
 * The player points at named panels; [hovered] is the one under the cursor, so a page can
 * light it up simply by choosing a different style for it in [view].
 */
abstract class Page {

    internal var session: PageSession? = null

    /**
     * Whether the player points with their own mouse — their client runs the companion mod
     * (see [ru.voidrp.ui.input.ClientPointer]) — rather than with their look. For hints:
     * "look to move" is wrong for them, and Escape goes back where crouching does otherwise.
     */
    val pointsWithMouse: Boolean get() = session?.fromClient == true

    /** The player this page is open for. */
    val player: Player get() = session?.player ?: error("This page is not open yet")

    /**
     * What the page is being drawn on: 1024 units tall, as wide as this player's screen.
     *
     * A page reads it the way a stylesheet reads a media query — lay the cards out in
     * three columns on a wide screen and two on a narrow one, and let [ru.voidrp.ui.layout.Size.Fill]
     * do the rest. Outside a session (a preview, a test) it is the default shape.
     */
    val viewport: ru.voidrp.ui.layout.Viewport
        get() = session?.viewport ?: viewportHint ?: ru.voidrp.ui.layout.Viewport.DEFAULT

    /** The screen to lay out for when there is no player — how a preview draws a page. */
    var viewportHint: ru.voidrp.ui.layout.Viewport? = null

    /** The id of the panel under the cursor, if any. */
    open val hovered: String? get() = session?.hovered

    /** Where the cursor is on the canvas. */
    val cursorX: Int get() = session?.cursorX ?: 0
    val cursorY: Int get() = session?.cursorY ?: 0

    /** Where a named panel ended up when the page was last laid out. */
    fun region(id: String): Layout.Region? = session?.region(id)

    /**
     * The colours that must reach the edges of the screen, whatever shape it turns out to
     * be — painted behind everything, wider than the canvas on both sides.
     *
     * A page is laid out for the screen the player said they have, and no window is
     * exactly a named format: a title bar and a task bar take a slice out of the height,
     * so a maximised 1920×1080 window is nearer 1.89 than 1.78. The difference is a strip
     * of the world down one side. Listing the page's background here fills those strips,
     * in order, back to front.
     *
     * Every layer the canvas is painted with has to be here, or the strips come out a
     * shade apart from the page and read as a frame: seen on a 21:9 window, where the
     * screen's own second wash was missing and the edges were darker by a visible step.
     * [bleedOf] takes them off a style so none is forgotten.
     */
    open val bleed: List<Paint> get() = emptyList()

    /** Every flat layer a style paints — its background, then its second wash. */
    protected fun bleedOf(style: ru.voidrp.ui.style.Style): List<Paint> =
        listOfNotNull(style.background as? Paint, style.overlay as? Paint)

    /**
     * Whether this page is drawn again when the pointer moves onto something else.
     *
     * Off by default, and the default is the right answer for nearly every page: the
     * highlight under the pointer rides the pointer's own bar, at frame rate, for a few
     * glyphs — while the page itself is tens of kilobytes, and resending it every time the
     * pointer crosses a card is felt as the pointer stuttering.
     *
     * Turn it on for a page whose **contents** change with what is hovered — a preview
     * panel that follows the list, say — rather than one that only wants a highlight. It
     * is a property of the page rather than a setting of the server, because it is a
     * property of the page. (`input.redraw-on-hover` in the config turns it on for all of
     * them, and stays for compatibility.)
     */
    open val redrawsOnHover: Boolean get() = false

    /** What the page looks like right now. Called again whenever something changes. */
    abstract fun view(): View

    /**
     * What to show next to the cursor, usually depending on [hovered].
     *
     * Tooltips ride a boss bar of their own, with the highlight, so one appears without
     * the page being redrawn.
     */
    open fun tooltip(): View? = null

    /** The player clicked a named panel. */
    open fun onClick(id: String, button: Button) {}

    /**
     * The button is being held over a named panel — a drag.
     *
     * [x] and [y] are where the cursor is on the canvas, so a scrollbar or a slider can
     * work out what the player means by it.
     */
    open fun onDrag(id: String, x: Int, y: Int) {}

    /**
     * The player chose hotbar slot [key], 1 to 9 — by pressing the number or by scrolling
     * onto it.
     *
     * It is a choice rather than a keystroke: the hotbar really moves, the player sees
     * which slot is lit, and choosing the one already chosen says nothing. That suits
     * tabs and modes, which is what number keys are good for in an interface.
     *
     * Only reaches pages that ask for it with [usesKeys], because the game sends the same
     * packet for a number key and for the wheel. On such a page the wheel steps through the
     * slots and arrives here too, and [onScroll] is not called: the held slot is the page's
     * choice. A page that can also be switched another way — a tab clicked with the mouse —
     * moves the slot along with [holdKey], so the keys carry on from where it is.
     */
    open fun onKey(key: Int) {}

    /** Moves the player's hotbar to slot [key], 1 to 9. See [onKey]. */
    protected fun holdKey(key: Int) {
        runCatching { player.inventory.heldItemSlot = (key - 1).coerceIn(0, 8) }
    }

    /** Whether hotbar slots reach [onKey] instead of being read as scrolling. */
    open val usesKeys: Boolean get() = false

    /** The player scrolled; [direction] is 1 down the list and −1 up. */
    open fun onScroll(direction: Int) {}

    /**
     * The page has been put on screen — opened, or pushed on top of another. Called once,
     * before it is first drawn.
     *
     * The place to start fetching what it shows. Do the fetching off the server thread and
     * call [refresh] when the answer is in: that is safe from any thread.
     */
    open fun onOpen() {}

    /** The page is going away, whether the player closed it or something else did. */
    open fun onClose() {}

    /**
     * Asks the player to type something, then hands the answer back.
     *
     * The page stays on screen while the game's own text field is open, so this reads as
     * a field on the page rather than a detour through chat.
     *
     * [initial] is what the field already holds — the value so far, not a placeholder. A
     * hint passed there lands in the dialog as text the player has to delete first.
     */
    fun prompt(
        title: String,
        label: String,
        initial: String = "",
        hint: String? = null,
        maxLength: Int = 128,
        onSubmit: Answer,
    ) {
        session?.prompt(title, label, initial, hint, maxLength) { onSubmit.take(it) }
    }

    /**
     * Draw the page again, because something it shows has changed.
     *
     * Safe from any thread — like [push], [back] and [close], a call from off the server
     * thread is carried out on the next tick. So a page can fetch what it shows
     * asynchronously and simply call this when the answer arrives.
     */
    fun refresh() {
        session?.refresh()
    }

    /** Opens another page on top of this one. Crouching, or [back], returns here. */
    fun push(next: Page) {
        session?.push(next)
    }

    /** Goes back to the page this one was opened from, if there is one. */
    fun back(): Boolean = session?.back() ?: false

    /** Close this page. */
    fun close() {
        session?.close()
    }
}
