package ml.mypals.carpetgui.ui.theme;

import ml.mypals.carpetgui.ui.core.Surface;

/**
 * Single source of truth for every color the GUI uses.
 * Style: Windows 11 Acrylic — neutral dark frosted glass over the (blurred,
 * where the game version supports it) world, white text, one restrained
 * Windows-blue accent. No color tint in the grays: every background is a
 * neutral gray or a white/black alpha overlay, so the only hue on screen is
 * the accent and the semantic colors.
 *
 * Layering (beta.8: user asked 80% transparent / 20% blur; beta.9:
 * borders hidden, separation by fill contrast only):
 *  - BG_SCREEN is a very light veil; the game stays clearly visible.
 *  - BG_PANEL is #383838 at 20% opacity (80% transparent). Vanilla blur
 *    is all-or-nothing with no strength control, and full blur was far
 *    too strong, so blur stays OFF; the frosted feel comes from this
 *    tint plus slightly darker translucent cards (BG_ROW) under bright
 *    text. No visible outlines anywhere (see BORDER_* below).
 *  - Rows/hover are white-alpha "subtle fills" (WinUI style): they lift
 *    whatever is underneath instead of painting another opaque gray.
 *  - Flyouts/dialogs float over content, so they are near-opaque.
 *
 * Accent discipline: ACCENT marks selection, switches and focus only,
 * via fills — beta.9 removed visible borders, so BORDER_* are kept
 * near-invisible (alpha <= 0x14) purely so existing acrylic/outline
 * call sites paint nothing perceptible; hierarchy is fill contrast.
 */
public final class UITheme {
    private UITheme() {
    }

    // ── Backgrounds (all ARGB, neutral gray / alpha overlays) ────────────
    /** Full-screen veil behind the window. Deliberately translucent so the
     *  game (blurred on 1.20.5+) shows through the acrylic. */
    public static final int BG_SCREEN = 0x142E2E2E;
    /** Main window acrylic tint: #383838 at 20% (80% transparent). */
    public static final int BG_PANEL = 0x33383838;
    /** Floating flyout (dropdown): #3A3A3A at 55% — floats over content,
     *  so it must stay readable without the screen veil under it. */
    public static final int BG_FLYOUT = 0x8C3A3A3A;
    /** Modal dialog acrylic: same tier as flyout. */
    public static final int BG_DIALOG = 0x8C3A3A3A;
    /** A row inside a panel: white subtle fill, 10%. */
    public static final int BG_ROW = 0x59282828;
    /** Hover state: white subtle fill, 20% — clearly above BG_ROW. */
    public static final int BG_HOVER = 0x33FFFFFF;
    /** Selected state: Windows blue at 40% over the panel, so the active
     *  tab/category reads at a glance instead of blending into hover. */
    public static final int BG_SELECTED = 0x664CC2FF;
    /** Inset wells: search row, scroll areas. A step darker than the
     *  panel (recessed) without going near-black. */
    public static final int BG_INSET = 0x40222222;
    /** Text-box fill (beta.9): white at 8% over the panel/inset — the
     *  vanilla EditBox solid-black bordered background is disabled in
     *  TextBoxComponent and replaced by this translucent acrylic lift,
     *  painted by VanillaWidgetComponent behind the text. */
    public static final int BG_TEXTBOX = 0x14FFFFFF;
    /** Focus cue for text boxes: a faint accent underline only. */
    public static final int TEXTBOX_FOCUS_UNDERLINE = 0x994CC2FF;
    /** Scrollbar thumb (beta.9): neutral white at 30%, 2-3px, no blue.
     *  ScrollContainer.Scrollbar.flat fades it out ~750ms after the last
     *  scroll/hover/drag, so at rest it is invisible. */
    public static final int SCROLLBAR_THUMB = 0x4DFFFFFF;
    /** Slider track: white at 20%. (Was BORDER_SUBTLE, which beta.9 made
     *  near-invisible — the track itself must stay readable.) */
    public static final int SLIDER_TRACK = 0x33FFFFFF;
    /** Translucent scrim behind modal dialogs: black at 50%. */
    public static final int BG_SCRIM = 0x80000000;

    // ── Borders: hidden in beta.9 (alpha <= 0x14, near-invisible) ───────
    // Cards/rows/categories/tabs/buttons separate by fill contrast
    // (BG_ROW / BG_HOVER / BG_SELECTED), not outlines. These constants
    // stay so every Surface.acrylic/outline call site keeps compiling
    // and simply paints (almost) nothing; the window edge is likewise
    // only this faint. Selection/hover/checked states already change
    // their fill, so no state relies on a border alone.
    /** Resting border: white at ~7% — effectively no outline. */
    public static final int BORDER_SUBTLE = 0x12FFFFFF;
    /** Top-edge highlight: white at 8% — no visible light-catch line. */
    public static final int BORDER_HIGHLIGHT = 0x14FFFFFF;
    /** Selected/hover/checked outline: accent at 8% — fill carries it. */
    public static final int BORDER_ACCENT = 0x144CC2FF;

    // ── Accent: Windows blue, used sparingly (selection/switch/focus) ────
    public static final int ACCENT = 0xFF4CC2FF;
    /** Accent hover lift. */
    public static final int ACCENT_HOVER = 0xFF5CC8FF;
    /** Accent pressed / dimmed: inactive tab strips, disabled hints. */
    public static final int ACCENT_DIM = 0xFF3A9AD6;
    /** Text/icon color on top of a filled accent surface. */
    public static final int TEXT_ON_ACCENT = 0xFF0A1A24;
    /** Gold kept only for the "modified" asterisk (semantic, not decorative). */
    public static final int MODIFIED_GOLD = 0xFFFFC24B;
    /** Warning / missing-translation hint amber. */
    public static final int WARN_AMBER = 0xFFFFB84D;
    /** Success green (rule changed ✓, value true). */
    public static final int SUCCESS = 0xFF7ED491;
    /** Danger red (value false, destructive buttons). */
    public static final int DANGER = 0xFFFF7B6B;

    // ── Text tiers (white/grays, readable on the stacked acrylic) ────────
    public static final int TEXT_PRIMARY = 0xFFFFFFFF;
    public static final int TEXT_SECONDARY = 0xFFDEDEDE;
    public static final int TEXT_MUTED = 0xFFB8B8B8;
    public static final int TEXT_DISABLED = 0xFF8A8A8A;

    // ── Surface helpers ───────────────────────────────────────────────────
    // Full acrylic (rounded + highlight border + soft shadow) is reserved
    // for the few large/floating surfaces. Rows stay flat single-fill:
    // a list can show dozens of rows, and per-row shadow/rounded strips
    // would multiply fill calls and bleed into neighbouring rows.

    /** The main window: full acrylic, 8px corners, soft shadow. */
    public static Surface window() {
        return Surface.acrylic(BG_PANEL, BORDER_SUBTLE, BORDER_HIGHLIGHT, 8, true);
    }

    /** Card/panel inside the window: acrylic fill + border, 4px corners,
     *  no shadow (panels repeat inside scroll areas). Callers should not
     *  stack a square Surface.outline on top — the border is built in. */
    public static Surface panel() {
        return Surface.acrylic(BG_PANEL, BORDER_SUBTLE, BORDER_HIGHLIGHT, 4, false);
    }

    /** Dropdown / context flyout: opaque acrylic, 6px corners, shadow. */
    public static Surface flyout() {
        return Surface.acrylic(BG_FLYOUT, BORDER_SUBTLE, BORDER_HIGHLIGHT, 6, true);
    }

    /** Modal dialog: opaque acrylic, 8px corners, shadow. */
    public static Surface dialog() {
        return Surface.acrylic(BG_DIALOG, BORDER_SUBTLE, BORDER_HIGHLIGHT, 8, true);
    }

    /** Full-screen veil over the game, behind the window. */
    public static Surface screenVeil() {
        return Surface.flat(BG_SCREEN);
    }

    /** Scrim behind a modal dialog. */
    public static Surface scrim() {
        return Surface.flat(BG_SCRIM);
    }

    public static Surface row() {
        return Surface.flat(BG_ROW);
    }

    public static Surface rowHover() {
        return Surface.flat(BG_HOVER);
    }

    public static Surface selected() {
        return Surface.flat(BG_SELECTED);
    }

    public static Surface inset() {
        return Surface.flat(BG_INSET);
    }
}
