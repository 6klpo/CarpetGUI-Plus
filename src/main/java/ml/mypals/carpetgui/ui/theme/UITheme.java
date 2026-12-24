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
 * Layering (alphas stack, so the effective backdrop stays dark enough for
 * white text even over snow/sky):
 *  - BG_SCREEN is a light veil over the game; the game stays visible.
 *  - BG_PANEL (70% neutral) over that veil lands at ~82% dark neutral.
 *  - Rows/hover are white-alpha "subtle fills" (WinUI style): they lift
 *    whatever is underneath instead of painting another opaque gray.
 *  - Flyouts/dialogs float over content, so they are more opaque.
 *
 * Accent discipline: ACCENT marks selection, switches and focus only.
 * Borders are hairline translucent white; the top edge gets a brighter
 * highlight line (the acrylic "light catching the edge" cue).
 */
public final class UITheme {
    private UITheme() {
    }

    // ── Backgrounds (all ARGB, neutral gray / alpha overlays) ────────────
    /** Full-screen veil behind the window. Deliberately translucent so the
     *  game (blurred on 1.20.5+) shows through the acrylic. */
    public static final int BG_SCREEN = 0x66202020;
    /** Main window / panel acrylic tint: #2B2B2B at 70%. */
    public static final int BG_PANEL = 0xB32B2B2B;
    /** Floating flyout (dropdown): #2C2C2C at 85% — floats over content,
     *  so it must stay readable without the screen veil under it. */
    public static final int BG_FLYOUT = 0xD92C2C2C;
    /** Modal dialog acrylic: same tier as flyout. */
    public static final int BG_DIALOG = 0xD92C2C2C;
    /** A row inside a panel: white subtle fill, 6%. */
    public static final int BG_ROW = 0x0FFFFFFF;
    /** Hover state: white subtle fill, 14%. */
    public static final int BG_HOVER = 0x24FFFFFF;
    /** Selected state: Windows blue at 22% over the panel. */
    public static final int BG_SELECTED = 0x384CC2FF;
    /** Inset wells: search box, inputs, scroll areas. #1A1A1A at 40%,
     *  darkens the panel beneath instead of replacing it. */
    public static final int BG_INSET = 0x661A1A1A;
    /** Translucent scrim behind modal dialogs: black at 50%. */
    public static final int BG_SCRIM = 0x80000000;

    // ── Borders: hairline translucent white + brighter top highlight ─────
    /** Resting 1px border: white at 18%. */
    public static final int BORDER_SUBTLE = 0x2EFFFFFF;
    /** Top-edge highlight line: white at 35%. */
    public static final int BORDER_HIGHLIGHT = 0x59FFFFFF;
    /** Focus / checked outline: Windows blue at 70%. */
    public static final int BORDER_ACCENT = 0xB34CC2FF;

    // ── Accent: Windows blue, used sparingly (selection/switch/focus) ────
    public static final int ACCENT = 0xFF4CC2FF;
    /** Accent hover lift. */
    public static final int ACCENT_HOVER = 0xFF5CC8FF;
    /** Accent pressed / dimmed: inactive tab strips, disabled hints. */
    public static final int ACCENT_DIM = 0xFF2F7FA8;
    /** Text/icon color on top of a filled accent surface. */
    public static final int TEXT_ON_ACCENT = 0xFF0A1A24;
    /** Gold kept only for the "modified" asterisk (semantic, not decorative). */
    public static final int MODIFIED_GOLD = 0xFFFFC24B;
    /** Warning / missing-translation hint amber. */
    public static final int WARN_AMBER = 0xFFE0A24B;
    /** Success green (rule changed ✓, value true). */
    public static final int SUCCESS = 0xFF6FBF73;
    /** Danger red (value false, destructive buttons). */
    public static final int DANGER = 0xFFE06C60;

    // ── Text tiers (white/grays, readable on the stacked acrylic) ────────
    public static final int TEXT_PRIMARY = 0xFFFFFFFF;
    public static final int TEXT_SECONDARY = 0xFFC2C2C2;
    public static final int TEXT_MUTED = 0xFF9A9A9A;
    public static final int TEXT_DISABLED = 0xFF6E6E6E;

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
