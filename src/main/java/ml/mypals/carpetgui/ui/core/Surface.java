package ml.mypals.carpetgui.ui.core;

/**
 * A component background painter. Colors are passed in by the caller
 * (see ui.theme.UITheme, the single palette source); this layer only
 * knows how to paint: flat fills, outlines, and the Windows Acrylic
 * treatment (translucent rounded fill + hairline border with a brighter
 * top highlight + optional soft shadow).
 *
 * There is no real backdrop blur at this layer — blurring the world is a
 * screen-level vanilla effect (see BaseOwoScreen). Acrylic here is the
 * tint/border/shadow half of the material; over a blurred background it
 * reads as frosted glass, over an unblurred one as translucent dark glass.
 */
public interface Surface {
   Surface BLANK = (context, component) -> {
   };

   /**
    * Legacy vanilla menu gradient, retinted to the neutral acrylic grays.
    * Kept for compatibility; new code should use UITheme.dialog() /
    * UITheme.flyout() (rounded acrylic) or UITheme.scrim() (overlay dim).
    */
   Surface VANILLA_TRANSLUCENT = (context, component) -> context.drawGradientRect(component.carpetGUI$x(), component.carpetGUI$y(), component.carpetGUI$width(), component.carpetGUI$height(), 0xD92C2C2C, 0xD92C2C2C, 0xCC242424, 0xCC242424);

   /**
    * Legacy stub: there never was a per-surface blur. Returns the neutral
    * screen veil tint (matches UITheme.BG_SCREEN) so old callers keep the
    * intended look; real background blur happens in BaseOwoScreen.
    */
   static Surface blur(float quality, float size) {
      return flat(0x66202020);
   }

   static Surface flat(int color) {
      return (context, component) -> context.fill(component.carpetGUI$x(), component.carpetGUI$y(), component.carpetGUI$x() + component.carpetGUI$width(), component.carpetGUI$y() + component.carpetGUI$height(), color);
   }

   static Surface outline(int color) {
      return (context, component) -> context.drawRectOutline(component.carpetGUI$x(), component.carpetGUI$y(), component.carpetGUI$width(), component.carpetGUI$height(), color);
   }

   /**
    * Windows Acrylic surface with the default 6px corner radius and a
    * soft drop shadow. For repeated/inline panels prefer the no-shadow
    * variant via {@link #acrylic(int, int, int, int, boolean)}.
    *
    * @param fill      translucent tint painted over whatever is beneath
    * @param border    1px hairline border color (translucent white)
    * @param highlight brighter color for the top edge (light catch)
    */
   static Surface acrylic(int fill, int border, int highlight) {
      return acrylic(fill, border, highlight, 6, true);
   }

   /**
    * @param radius corner radius in px (clamped to half the smaller side);
    *               corners are faked with horizontal fill strips, so cost
    *               is ~2*radius extra fills — fine for windows/flyouts,
    *               wasteful for dozens of list rows (keep those flat).
    * @param shadow draw a 3-layer offset translucent-black shadow outside
    *               the component bounds (may clip at scissor/screen edges)
    */
   static Surface acrylic(int fill, int border, int highlight, int radius, boolean shadow) {
      return (context, component) -> {
         int x = component.carpetGUI$x();
         int y = component.carpetGUI$y();
         int width = component.carpetGUI$width();
         int height = component.carpetGUI$height();
         if (width <= 0 || height <= 0) {
            return;
         }
         int r = Math.max(0, Math.min(radius, Math.min(width, height) / 2));
         if (shadow) {
            SurfaceDrawing.softShadow(context, x, y, width, height, r);
         }
         SurfaceDrawing.fillRounded(context, x, y, width, height, r, fill);
         SurfaceDrawing.borderRounded(context, x, y, width, height, r, border, highlight);
      };
   }

   void draw(OwoUIGraphics var1, ParentUIComponent var2);

   default Surface and(Surface surface) {
      if (surface == null) {
         return this;
      }
      return (context, component) -> {
         this.draw(context, component);
         surface.draw(context, component);
      };
   }
}

/**
 * Strip-based rounded-rect painting on top of OwoUIGraphics.fill
 * (x1, y1, x2, y2, argb) — the only fill primitive available on every
 * supported version, so no conditional-compilation branches are needed.
 */
final class SurfaceDrawing {
   private SurfaceDrawing() {
   }

   /** Horizontal inset of the corner circle on row {@code dy} from the top. */
   private static int cornerInset(int radius, int dy) {
      double d = radius - dy - 0.5;
      double chord = Math.sqrt(Math.max(0.0, (double) radius * radius - d * d));
      return (int) Math.round(radius - chord);
   }

   static void fillRounded(OwoUIGraphics context, int x, int y, int width, int height, int radius, int color) {
      if (radius <= 0) {
         context.fill(x, y, x + width, y + height, color);
         return;
      }
      // Middle band spans the full width; only the corner rows are inset.
      context.fill(x, y + radius, x + width, y + height - radius, color);
      for (int dy = 0; dy < radius; dy++) {
         int inset = cornerInset(radius, dy);
         context.fill(x + inset, y + dy, x + width - inset, y + dy + 1, color);
         context.fill(x + inset, y + height - 1 - dy, x + width - inset, y + height - dy, color);
      }
   }

   static void borderRounded(OwoUIGraphics context, int x, int y, int width, int height, int radius, int border, int highlight) {
      if (radius <= 0) {
         context.fill(x, y, x + width, y + 1, highlight);
         context.fill(x, y + height - 1, x + width, y + height, border);
         context.fill(x, y + 1, x + 1, y + height - 1, border);
         context.fill(x + width - 1, y + 1, x + width, y + height - 1, border);
         return;
      }
      int topInset = cornerInset(radius, 0);
      // Top edge carries the highlight; bottom/sides the resting border.
      context.fill(x + topInset, y, x + width - topInset, y + 1, highlight);
      context.fill(x + topInset, y + height - 1, x + width - topInset, y + height, border);
      context.fill(x, y + radius, x + 1, y + height - radius, border);
      context.fill(x + width - 1, y + radius, x + width, y + height - radius, border);
      // Corner pixels, one per corner row; the top two rows keep the
      // highlight so the light catch wraps slightly around the corners.
      for (int dy = 1; dy < radius; dy++) {
         int inset = cornerInset(radius, dy);
         int topColor = dy <= 1 ? highlight : border;
         context.fill(x + inset, y + dy, x + inset + 1, y + dy + 1, topColor);
         context.fill(x + width - 1 - inset, y + dy, x + width - inset, y + dy + 1, topColor);
         context.fill(x + inset, y + height - 1 - dy, x + inset + 1, y + height - dy, border);
         context.fill(x + width - 1 - inset, y + height - 1 - dy, x + width - inset, y + height - dy, border);
      }
   }

   /**
    * Three expanding translucent-black rounded layers, offset downward.
    * Alpha stacks to ~30% right at the edge and feathers out — a cheap
    * approximation of the Win11 flyout shadow (no blur pass available).
    */
   static void softShadow(OwoUIGraphics context, int x, int y, int width, int height, int radius) {
      fillRounded(context, x - 2, y + 3, width + 4, height, radius + 2, 0x14000000);
      fillRounded(context, x - 1, y + 2, width + 2, height, radius + 1, 0x1C000000);
      fillRounded(context, x, y + 1, width, height, radius, 0x26000000);
   }
}
