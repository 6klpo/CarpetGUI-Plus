package ml.mypals.carpetgui.ui.theme;

import ml.mypals.carpetgui.ui.core.Surface;

/**
 * Single source of truth for every color the GUI uses. Style: quiet, dark,
 * understated — one muted accent instead of scattered one-off magic numbers.
 *
 * Palette logic (all ARGB):
 *  - backgrounds stack darker as layers go down (panel < row < inset)
 *  - one accent (muted teal-blue) marks selection/interactivity
 *  - borders are barely-there; contrast comes from elevation, not outlines
 */
public final class UITheme {
    private UITheme() {
    }

    // ── Backgrounds (industry dark-standard: tinted near-grays, never pure black) ──
    /** Screen backdrop behind everything. Cool-tinted near-black. */
    public static final int BG_SCREEN = 0xF0101216;
    /** Main panel surface — the #121212-class baseline, one cool step up. */
    public static final int BG_PANEL = 0x4D0E1116;
    /** A row inside a panel; one micro-step lighter (elevation by lightness). */
    public static final int BG_ROW = 0x330E1116;
    /** Inset wells: search box, inputs, scroll areas — darkest tier. */
    public static final int BG_INSET = 0x8C0A0C10;
    /** Hover state: subtle lift, still quiet. */
    public static final int BG_HOVER = 0x550E1116;
    /** Selected state (active tab, checked category): accent-tinted, low saturation. */
    public static final int BG_SELECTED = 0x5E1E3A4A;
    /** Translucent scrim behind modal dialogs. */
    public static final int BG_SCRIM = 0x66000000;

    // ── Borders: hairlines only (semi-transparent white / accent whisper) ──
    public static final int BORDER_SUBTLE = 0x24FFFFFF;
    public static final int BORDER_ACCENT = 0x404E8E9E;

    // ── Accent: single desaturated fog-blue, used sparingly ──────────────
    public static final int ACCENT = 0xFF6D9CAD;
    /** Accent, dimmed: inactive tab strips, disabled hints. */
    public static final int ACCENT_DIM = 0xFF415862;
    /** Gold kept only for the "modified" asterisk (semantic, not decorative). */
    public static final int MODIFIED_GOLD = 0xFFFFC24B;
    /** Warning / missing-translation hint amber. */
    public static final int WARN_AMBER = 0xFFE0A24B;
    /** Success green (rule changed ✓, value true). */
    public static final int SUCCESS = 0xFF5FA97C;
    /** Danger red (value false, destructive buttons). */
    public static final int DANGER = 0xFFC7564E;

    // ── Text tiers (never pure white; three calm grays) ──────────────────
    public static final int TEXT_PRIMARY = 0xFFE4E7EA;
    public static final int TEXT_SECONDARY = 0xFF9BA3AB;
    public static final int TEXT_MUTED = 0xFF666D74;

    // ── Legacy-value mapping helpers (old magic number → themed) ─────────
    public static Surface panel() {
        return Surface.flat(BG_PANEL);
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
