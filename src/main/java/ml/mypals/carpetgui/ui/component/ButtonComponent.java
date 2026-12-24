package ml.mypals.carpetgui.ui.component;

import java.util.function.Consumer;
import ml.mypals.carpetgui.ui.UI;
import ml.mypals.carpetgui.ui.core.CursorStyle;
import ml.mypals.carpetgui.ui.core.OwoUIGraphics;
import ml.mypals.carpetgui.ui.core.Sizing;
import ml.mypals.carpetgui.ui.theme.UITheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
//? if <26.1 {
/*import net.minecraft.client.gui.GuiGraphics;
*///?} else {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?}
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public class ButtonComponent extends Button {
   // Retained for compatibility; the button itself is now painted as a
   // rounded acrylic pill (below) instead of these vanilla nine-patches,
   // which were the square, textured outlier next to every other button.
   public static final Identifier ACTIVE_TEXTURE = UI.id("button/active");
   public static final Identifier HOVERED_TEXTURE = UI.id("button/hovered");
   public static final Identifier DISABLED_TEXTURE = UI.id("button/disabled");
   protected boolean textShadow;

   //? if <1.19.3 {
   /*public int getX() { return this.x; }
   public int getY() { return this.y; }
   *///?}

   protected ButtonComponent(Component message, Consumer<ButtonComponent> onPress) {
      //? if <1.19 {
      /*super(0, 0, 0, 0, message, (button) -> onPress.accept((ButtonComponent)button));
      *///?} else {
      super(0, 0, 0, 0, message, (button) -> onPress.accept((ButtonComponent)button), Button.DEFAULT_NARRATION);
      //?}
      // Flat mockup-C caption; the API stays for callers that want it.
      this.textShadow = false;
      this.sizing(Sizing.content());
   }

   //? if <1.19.3 {
   /*@Override
   public void renderButton(com.mojang.blaze3d.vertex.PoseStack poseStack, int mouseX, int mouseY, float a) {
      this.renderContents(OwoUIGraphics.of(new GuiGraphics(Minecraft.getInstance(), poseStack, Minecraft.getInstance().renderBuffers().bufferSource())), mouseX, mouseY, a);
   }
   *///?} elif <1.20 {
   /*@Override
   public void renderWidget(com.mojang.blaze3d.vertex.PoseStack poseStack, int mouseX, int mouseY, float a) {
      this.renderContents(OwoUIGraphics.of(new GuiGraphics(Minecraft.getInstance(), poseStack, Minecraft.getInstance().renderBuffers().bufferSource())), mouseX, mouseY, a);
   }
   *///?}

   //? if <26.1 {
   /*protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float a) {
   *///?} elif >=26.4 {
   /*protected void extractContents(GuiGraphicsExtractor graphics) {
   *///?} else {
   protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
   //?}
      // Mockup-C pill, same states as ScreenUtils.pillSurface: neutral
      // acrylic fill + hairline border/top highlight at rest, accent
      // tint + accent border + soft shadow on hover, dimmed when
      // disabled. Surface.acrylic cannot be reused here — it paints a
      // ParentUIComponent and this is a vanilla Button widget — so the
      // strip painter is mirrored in drawPill below.
      boolean hover = this.active && this.isHovered;
      int fill = !this.active ? UITheme.BG_ROW : hover ? UITheme.BG_SELECTED : UITheme.BG_HOVER;
      int border = hover ? UITheme.BORDER_ACCENT : UITheme.BORDER_SUBTLE;
      drawPill((OwoUIGraphics)graphics, this.getX(), this.getY(), this.width, this.height, fill, border, hover);

      Font textRenderer = Minecraft.getInstance().font;
      int color = this.active ? UITheme.TEXT_PRIMARY : UITheme.TEXT_DISABLED;
      if (this.textShadow) {
         //? if <26.1 {
         /*graphics.drawCenteredString(textRenderer, this.getMessage(), this.getX() + this.width / 2, this.getY() + (this.height - 8) / 2, color);
         *///?} else {
         graphics.centeredText(textRenderer, this.getMessage(), this.getX() + this.width / 2, this.getY() + (this.height - 8) / 2, color);
         //?}
      } else {
         //? if <26.1 {
         /*graphics.drawString(textRenderer, this.getMessage(), (int)((float)this.getX() + (float)this.width / 2.0F - (float)textRenderer.width(this.getMessage()) / 2.0F), (int)((float)this.getY() + (float)(this.height - 8) / 2.0F), color, false);
         *///?} else {
         graphics.text(textRenderer, this.getMessage(), (int)((float)this.getX() + (float)this.width / 2.0F - (float)textRenderer.width(this.getMessage()) / 2.0F), (int)((float)this.getY() + (float)(this.height - 8) / 2.0F), color, false);
         //?}
      }
   }

   // Strip-based rounded pill on OwoUIGraphics.fill, mirroring
   // SurfaceDrawing (package-private in ui.core): fully rounded ends,
   // brighter top highlight, optional 3-layer soft shadow on hover.
   private static void drawPill(OwoUIGraphics graphics, int x, int y, int width, int height,
                                int fill, int border, boolean shadow) {
      if (width <= 0 || height <= 0) {
         return;
      }
      int radius = Math.min(width, height) / 2;
      if (shadow) {
         fillRounded(graphics, x - 2, y + 3, width + 4, height, radius + 2, 0x14000000);
         fillRounded(graphics, x - 1, y + 2, width + 2, height, radius + 1, 0x1C000000);
         fillRounded(graphics, x, y + 1, width, height, radius, 0x26000000);
      }
      fillRounded(graphics, x, y, width, height, radius, fill);
      borderRounded(graphics, x, y, width, height, radius, border, UITheme.BORDER_HIGHLIGHT);
   }

   private static int cornerInset(int radius, int dy) {
      double d = radius - dy - 0.5;
      double chord = Math.sqrt(Math.max(0.0, (double) radius * radius - d * d));
      return (int) Math.round(radius - chord);
   }

   private static void fillRounded(OwoUIGraphics graphics, int x, int y, int width, int height, int radius, int color) {
      if (radius <= 0) {
         graphics.fill(x, y, x + width, y + height, color);
         return;
      }
      graphics.fill(x, y + radius, x + width, y + height - radius, color);
      for (int dy = 0; dy < radius; dy++) {
         int inset = cornerInset(radius, dy);
         graphics.fill(x + inset, y + dy, x + width - inset, y + dy + 1, color);
         graphics.fill(x + inset, y + height - 1 - dy, x + width - inset, y + height - dy, color);
      }
   }

   private static void borderRounded(OwoUIGraphics graphics, int x, int y, int width, int height,
                                     int radius, int border, int highlight) {
      if (radius <= 0) {
         graphics.fill(x, y, x + width, y + 1, highlight);
         graphics.fill(x, y + height - 1, x + width, y + height, border);
         graphics.fill(x, y + 1, x + 1, y + height - 1, border);
         graphics.fill(x + width - 1, y + 1, x + width, y + height - 1, border);
         return;
      }
      int topInset = cornerInset(radius, 0);
      graphics.fill(x + topInset, y, x + width - topInset, y + 1, highlight);
      graphics.fill(x + topInset, y + height - 1, x + width - topInset, y + height, border);
      graphics.fill(x, y + radius, x + 1, y + height - radius, border);
      graphics.fill(x + width - 1, y + radius, x + width, y + height - radius, border);
      for (int dy = 1; dy < radius; dy++) {
         int inset = cornerInset(radius, dy);
         int topColor = dy <= 1 ? highlight : border;
         graphics.fill(x + inset, y + dy, x + inset + 1, y + dy + 1, topColor);
         graphics.fill(x + width - 1 - inset, y + dy, x + width - inset, y + dy + 1, topColor);
         graphics.fill(x + inset, y + height - 1 - dy, x + inset + 1, y + height - dy, border);
         graphics.fill(x + width - 1 - inset, y + height - 1 - dy, x + width - inset, y + height - dy, border);
      }
   }

   public ButtonComponent textShadow(boolean textShadow) {
      this.textShadow = textShadow;
      return this;
   }

   public boolean textShadow() {
      return this.textShadow;
   }

   public ButtonComponent active(boolean active) {
      this.active = active;
      return this;
   }

   public boolean active() {
      return this.active;
   }

   protected CursorStyle carpetGUI$preferredCursorStyle() {
      return CursorStyle.HAND;
   }
}
