package ml.mypals.carpetgui.ui.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
//? if >=1.21.11 {
import ml.mypals.carpetgui.mixin.ui.ClickableStyleFinderAccessor;
import net.minecraft.client.gui.ActiveTextCollector;
//?}
import ml.mypals.carpetgui.ui.base.BaseUIComponent;
import ml.mypals.carpetgui.ui.core.Color;
import ml.mypals.carpetgui.ui.core.HorizontalAlignment;
import ml.mypals.carpetgui.ui.core.Insets;
import ml.mypals.carpetgui.ui.core.OwoUIAdapter;
import ml.mypals.carpetgui.ui.core.OwoUIGraphics;
import ml.mypals.carpetgui.ui.core.Size;
import ml.mypals.carpetgui.ui.core.Sizing;
import ml.mypals.carpetgui.ui.core.VerticalAlignment;
import ml.mypals.carpetgui.ui.util.Observable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
//? if >=1.21.9 {
import net.minecraft.client.input.MouseButtonEvent;
//?} else {
/*import ml.mypals.carpetgui.compat.input.MouseButtonEvent;
*///?}
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

public class LabelComponent extends BaseUIComponent {
   protected final Font textRenderer;
   protected Component text;
   protected List<FormattedCharSequence> wrappedText;
   protected VerticalAlignment verticalTextAlignment;
   protected HorizontalAlignment horizontalTextAlignment;
   protected final Observable<Color> color;
   protected final Observable<Integer> lineHeight;
   protected final Observable<Integer> lineSpacing;
   protected boolean shadow;
   protected int maxWidth;
   protected boolean truncate;
   protected Function<@Nullable Style, Boolean> textClickHandler;

   protected LabelComponent(Component text) {
      this.textRenderer = Minecraft.getInstance().font;
      this.verticalTextAlignment = VerticalAlignment.TOP;
      this.horizontalTextAlignment = HorizontalAlignment.LEFT;
      this.color = Observable.<Color>of(Color.WHITE);
      Objects.requireNonNull(this.textRenderer);
      this.lineHeight = Observable.<Integer>of(9);
      this.lineSpacing = Observable.<Integer>of(2);
      //? if <26.2 {
      /*this.textClickHandler = (style) -> style != null && OwoUIGraphics.utilityScreen().handleTextClick(style, Minecraft.getInstance().screen);
      *///?} else {
      this.textClickHandler = (style) -> style != null && OwoUIGraphics.utilityScreen().handleTextClick(style, Minecraft.getInstance().gui.screen());
      //?}
      this.text = text == null ? Component.empty() : text;
      this.wrappedText = new ArrayList<>();
      this.shadow = false;
      this.maxWidth = Integer.MAX_VALUE;
      Observable.observeAll((Runnable)(() -> this.notifyParentIfMounted()), this.lineHeight, this.lineSpacing);
   }

   public LabelComponent text(Component text) {
      this.text = text == null ? Component.empty() : text;
      this.notifyParentIfMounted();
      return this;
   }

   public Component text() {
      return this.text;
   }

   public LabelComponent maxWidth(int maxWidth) {
      this.maxWidth = Math.max(1, maxWidth);
      this.notifyParentIfMounted();
      return this;
   }

   public int maxWidth() {
      return this.maxWidth;
   }

   /**
    * Single-line mode: text wider than the available width (maxWidth, the
    * sizing bound, or the space the parent offers, whichever is smallest)
    * is ellipsized instead of wrapped. For button captions, dropdown
    * entries and other controls whose height must not grow when a narrow
    * layout shrinks them.
    */
   public LabelComponent truncate(boolean truncate) {
      this.truncate = truncate;
      this.notifyParentIfMounted();
      return this;
   }

   public boolean truncate() {
      return this.truncate;
   }

   public LabelComponent shadow(boolean shadow) {
      this.shadow = shadow;
      return this;
   }

   public boolean shadow() {
      return this.shadow;
   }

   public LabelComponent color(Color color) {
      this.color.set(color == null ? Color.WHITE : color);
      return this;
   }

   public Observable<Color> color() {
      return this.color;
   }

   public LabelComponent verticalTextAlignment(VerticalAlignment verticalAlignment) {
      this.verticalTextAlignment = verticalAlignment;
      return this;
   }

   public VerticalAlignment verticalTextAlignment() {
      return this.verticalTextAlignment;
   }

   public LabelComponent horizontalTextAlignment(HorizontalAlignment horizontalAlignment) {
      this.horizontalTextAlignment = horizontalAlignment;
      return this;
   }

   public HorizontalAlignment horizontalTextAlignment() {
      return this.horizontalTextAlignment;
   }

   public LabelComponent lineHeight(int lineHeight) {
      this.lineHeight.set(Math.max(1, lineHeight));
      return this;
   }

   public int lineHeight() {
      return (Integer)this.lineHeight.get();
   }

   public LabelComponent lineSpacing(int lineSpacing) {
      this.lineSpacing.set(Math.max(0, lineSpacing));
      return this;
   }

   public int lineSpacing() {
      return (Integer)this.lineSpacing.get();
   }

   public LabelComponent textClickHandler(Function<@Nullable Style, Boolean> textClickHandler) {
      this.textClickHandler = textClickHandler;
      return this;
   }

   public Function<Style, Boolean> textClickHandler() {
      return this.textClickHandler;
   }

   protected int determineHorizontalContentSize(Sizing sizing) {
      // Iterative with a hard bound: a single unbreakable word wider than
      // the effective width stays wider after wrapping, so the previous
      // recursive re-wrap never terminated for such text. The measured
      // width never exceeds the effective cap (maxWidth / sizing bound /
      // offered space), so parents can trust it when clamping rows.
      int cap = this.effectiveTextWidth();
      for (int attempt = 0; attempt < 2; attempt++) {
         int widestText = 0;
         for(FormattedCharSequence line : this.wrappedText) {
            int width = this.textRenderer.width(line);
            if (width > widestText) {
               widestText = width;
            }
         }
         if (widestText <= cap) {
            return widestText;
         }
         if (attempt == 0) {
            this.wrapLines();
         } else {
            return cap;
         }
      }
      return cap;
   }

   protected int determineVerticalContentSize(Sizing sizing) {
      this.wrapLines();
      return this.textHeight();
   }

   public void carpetGUI$inflate(Size space) {
      // Record the offered space before wrapping: wrapLines caps at the
      // space the parent actually offers, and super.inflate would only
      // store it after the wrap had already used the stale width.
      this.space = space;
      this.wrapLines();
      super.carpetGUI$inflate(space);
   }

   /**
    * Width the text may occupy: the smallest of maxWidth, the sizing's
    * pixel bound, the resolved sizing width (fixed/fill), and the space
    * the parent offered. This is what lets a content-sized label shrink
    * (wrap or ellipsize) inside a narrow container instead of measuring
    * its full text width and overflowing.
    */
   protected int effectiveTextWidth() {
      Sizing sizing = (Sizing)this.horizontalSizing.get();
      int cap = Math.min(this.maxWidth, sizing.maxValue);
      int offered = this.space == null ? 0 : this.space.width()
         - ((Insets)this.margins.get()).horizontal();
      if (sizing.isContent()) {
         // Content width adds value*2 padding around the text itself.
         if (offered > 0) {
            cap = Math.min(cap, Math.max(1, offered - sizing.value * 2));
         }
      } else {
         int resolved = sizing.inflate(Math.max(0, offered), (s) -> this.maxWidth);
         cap = Math.min(cap, Math.max(1, resolved));
      }
      return Math.max(1, cap);
   }

   private void wrapLines() {
      int wrapWidth = this.effectiveTextWidth();
      Component shown = this.text == null ? Component.empty() : this.text;
      if (this.truncate) {
         this.wrappedText = new ArrayList<>(List.of(this.truncatedLine(shown, wrapWidth)));
         return;
      }
      this.wrappedText = this.textRenderer.split(shown, wrapWidth);
   }

   /** One line, ellipsized to fit {@code maxWidth} (style of the source kept). */
   protected FormattedCharSequence truncatedLine(Component shown, int maxWidth) {
      String plain = shown.getString();
      if (plain.isEmpty() || this.textRenderer.width(plain) <= maxWidth) {
         return shown.getVisualOrderText();
      }
      String ellipsis = "…";
      int budget = maxWidth - this.textRenderer.width(ellipsis);
      if (budget <= 0) {
         return Component.empty().getVisualOrderText();
      }
      int lo = 0;
      int hi = plain.length();
      while (lo < hi) {
         int mid = (lo + hi + 1) / 2;
         if (this.textRenderer.width(plain.substring(0, mid)) <= budget) {
            lo = mid;
         } else {
            hi = mid - 1;
         }
      }
      return Component.literal(plain.substring(0, lo) + ellipsis)
         .withStyle(shown.getStyle()).getVisualOrderText();
   }

   protected int textHeight() {
      if (this.wrappedText.isEmpty()) {
         return 0;
      }
      return Math.max(0, this.wrappedText.size() * (this.lineHeight() + this.lineSpacing()) - this.lineSpacing());
   }


   public void carpetGUI$draw(OwoUIGraphics graphics, int mouseX, int mouseY, float partialTicks, float delta) {
      graphics.push();
      try {
      graphics.translate(0.0F, 1.0F / (float)Minecraft.getInstance().getWindow().getGuiScale());
      //? if <26.1 {
      /*this.drawText((renderX, renderY, text, shadow, color) -> graphics.drawString(Minecraft.getInstance().font, text, renderX, renderY, color.argb(), shadow));
      *///?} else {
      this.drawText((renderX, renderY, text, shadow, color) -> graphics.text(Minecraft.getInstance().font, text, renderX, renderY, color.argb(), shadow));
      //?}
      } finally {
         graphics.pop();
      }
   }

   protected void drawText(LabelDrawFunction goodFunction) {
      int x = this.x;
      int y = this.y;
      if (((Sizing)this.horizontalSizing.get()).isContent()) {
         x += ((Sizing)this.horizontalSizing.get()).value;
      }

      if (((Sizing)this.verticalSizing.get()).isContent()) {
         y += ((Sizing)this.verticalSizing.get()).value;
      }

      switch (this.verticalTextAlignment) {
         case CENTER -> y += (this.height - this.textHeight()) / 2;
         case BOTTOM -> y += this.height - this.textHeight();
      }

      int lambdaX = x;
      int lambdaY = y;

      for(int i = 0; i < this.wrappedText.size(); ++i) {
         FormattedCharSequence renderText = (FormattedCharSequence)this.wrappedText.get(i);
         int renderX = lambdaX;
         switch (this.horizontalTextAlignment) {
            case CENTER -> renderX = lambdaX + (this.width - this.textRenderer.width(renderText)) / 2;
            case RIGHT -> renderX = lambdaX + (this.width - this.textRenderer.width(renderText));
         }

         int renderY = lambdaY + i * (this.lineHeight() + this.lineSpacing());
         int var10001 = this.lineHeight();
         Objects.requireNonNull(this.textRenderer);
         renderY += var10001 - 9;
         goodFunction.draw(renderX, renderY, renderText, this.shadow, (Color)this.color.get());
      }

   }

   public void drawTooltip(OwoUIGraphics context, int mouseX, int mouseY, float partialTicks, float delta) {
      Style style = this.styleAt(mouseX - this.x, mouseY - this.y);
      if (style != null) {
         super.drawTooltip(context, mouseX, mouseY, partialTicks, delta);
         //? if <26.1 {
         /*context.renderComponentHoverEffect(this.textRenderer, style, OwoUIAdapter.toScreen(mouseX), OwoUIAdapter.toScreen(mouseY));
         *///?} else {
         context.componentHoverEffect(this.textRenderer, style, OwoUIAdapter.toScreen(mouseX), OwoUIAdapter.toScreen(mouseY));
         //?}
      }
   }

   public boolean carpetGUI$shouldDrawTooltip(double mouseX, double mouseY) {
      Style hoveredStyle = this.styleAt((int)(mouseX - (double)this.x), (int)(mouseY - (double)this.y));
      return super.carpetGUI$shouldDrawTooltip(mouseX, mouseY) || hoveredStyle != null && hoveredStyle.getHoverEvent() != null && this.carpetGUI$isInBoundingBox(mouseX, mouseY);
   }

   public boolean carpetGUI$onMouseDown(MouseButtonEvent click, boolean doubled) {
      if (click.button() == 0 && this.textClickHandler != null
            && Boolean.TRUE.equals(this.textClickHandler.apply(this.styleAt((int)click.x(), (int)click.y())))) {
         return true;
      }
      return super.carpetGUI$onMouseDown(click, doubled);
   }

   //? if >=1.21.11 {
   protected @Nullable Style styleAt(int mouseX, int mouseY) {
      StyleCollector clickHandler = new StyleCollector(this.textRenderer, this.x + mouseX, this.y + mouseY);
      this.drawText((renderX, renderY, text, $, $$) -> clickHandler.accept(renderX, renderY, text));
      return clickHandler.result();
   }
   //?} else {
   /*protected @Nullable Style styleAt(int mouseX, int mouseY) {
      if (this.wrappedText.isEmpty()) return null;
      int lineIndex = Math.min(mouseY / Math.max(1, this.lineHeight() + this.lineSpacing()), this.wrappedText.size() - 1);
      if (lineIndex < 0 || lineIndex >= this.wrappedText.size()) return null;
      return this.textRenderer.getSplitter().componentStyleAtWidth(this.wrappedText.get(lineIndex), mouseX);
   }
   *///?}

   @FunctionalInterface
   protected interface LabelDrawFunction {
      void draw(int var1, int var2, FormattedCharSequence var3, boolean var4, Color var5);
   }

   //? if >=1.21.11 {
   private static class StyleCollector extends ActiveTextCollector.ClickableStyleFinder {
      public StyleCollector(Font font, int clickX, int clickY) {
         super(font, clickX, clickY);
         ClickableStyleFinderAccessor accessor = (ClickableStyleFinderAccessor) this;
         accessor.carpetGUI$setStyleScanner(accessor::carpetGUI$setResult);
      }
   }
   //?}
}
