package ml.mypals.carpetgui.ui.component;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import ml.mypals.carpetgui.mixin.ui.AbstractWidgetAccessor;
import ml.mypals.carpetgui.mixin.ui.EditBoxAccessor;
import ml.mypals.carpetgui.ui.core.CursorStyle;
import ml.mypals.carpetgui.ui.core.Insets;
import ml.mypals.carpetgui.ui.core.OwoUIGraphics;
import ml.mypals.carpetgui.ui.core.Size;
import ml.mypals.carpetgui.ui.core.Sizing;
import ml.mypals.carpetgui.ui.util.EventStream;
import ml.mypals.carpetgui.ui.theme.UITheme;
import ml.mypals.carpetgui.ui.util.Observable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
//? if >=1.21.9 {
import net.minecraft.client.input.KeyEvent;
//?} else {
/*import ml.mypals.carpetgui.compat.input.KeyEvent;
*///?}
import net.minecraft.network.chat.Component;

public class TextBoxComponent extends EditBox {
   protected final Observable<Boolean> showsBackground = Observable.<Boolean>of(((EditBoxAccessor)this).carpetGUI$bordered());
   protected final Observable<String> textValue = Observable.<String>of("");
   protected final EventStream<OnChanged> changedEvents = TextBoxComponent.OnChanged.newStream();
   protected Predicate<String> filter = Objects::nonNull;
   protected String suggestion = "";

   public Observable<String> textValue() {
      return this.textValue;
   }

   //? if <1.19.3 {
   /*@Override
   public void setFocused(boolean focused) {
      super.setFocused(focused);
   }
   *///?}

   protected TextBoxComponent(Sizing horizontalSizing) {
      super(Minecraft.getInstance().font, 0, 0, 0, 0, Component.empty());
      // beta.9: never use the vanilla bordered EditBox look — it paints a
      // solid-black slab with a gray outline over the acrylic panel, and
      // no caller ever turned it off, so every search/input box was a
      // black bar. Unbordered, vanilla draws only text/cursor/suggestion;
      // VanillaWidgetComponent paints the translucent BG_TEXTBOX fill and
      // the faint focus underline behind it. Content height becomes the
      // 9px text line (VanillaWidgetComponent), which parent rows center.
      super.setBordered(false);
      this.setTextColor(UITheme.TEXT_PRIMARY);
      this.setTextColorUneditable(UITheme.TEXT_MUTED);
      this.textValue.observe(str -> this.changedEvents.sink().onChanged(str));
      this.sizing(horizontalSizing, Sizing.content());
      this.showsBackground.observe((a) -> this.carpetGUI$widgetWrapper().notifyParentIfMounted());
   }

   @Override
   public void setSuggestion(String suggestion) {
      this.suggestion = suggestion == null ? "" : suggestion;
      super.setSuggestion(this.clippedSuggestion());
   }

   // Vanilla EditBox draws the suggestion without clipping, so a long
   // hint in a narrow box renders outside the box bounds (beta.5
   // screenshot). Clip it to the current inner width with an ellipsis;
   // the full text is kept in this.suggestion and re-clipped on inflate
   // when the width changes.
   private String clippedSuggestion() {
      int inner = this.getWidth() - (((EditBoxAccessor)this).carpetGUI$bordered() ? 12 : 4);
      if (inner <= 0 || this.suggestion.isEmpty()
            || Minecraft.getInstance().font.width(this.suggestion) <= inner) {
         return this.suggestion;
      }
      String ellipsis = "…";
      int budget = inner - Minecraft.getInstance().font.width(ellipsis);
      if (budget <= 0) {
         return "";
      }
      return Minecraft.getInstance().font.plainSubstrByWidth(this.suggestion, budget) + ellipsis;
   }

   /**
    * Width the text itself needs: the wider of the current value and the
    * suggestion, plus EditBox inner padding and cursor room. This is the
    * content measurement; it follows the text instead of a hardcoded
    * fallback width.
    */
   public int measuredContentWidth() {
      int textWidth = Minecraft.getInstance().font.width(this.getValue() == null ? "" : this.getValue());
      int suggestionWidth = Minecraft.getInstance().font.width(this.suggestion);
      boolean bordered = ((EditBoxAccessor)this).carpetGUI$bordered();
      return Math.max(textWidth, suggestionWidth) + (bordered ? 12 : 4);
   }

   public void carpetGUI$inflate(Size space) {
      Sizing horizontal = (Sizing)this.carpetGUI$horizontalSizing().get();
      int available = Math.max(0, space.width() - ((Insets)this.carpetGUI$margins().get()).horizontal());
      if (horizontal.isContent()) {
         // VanillaWidgetComponent measures an EditBox by its current widget
         // width, which is sticky once set. Feed it the freshly measured
         // text width (clamped to the offered space) before inflating so
         // content sizing tracks the text and the container.
         int measured = this.measuredContentWidth();
         if (available > 0) {
            measured = Math.min(measured, available);
         }
         // Accessor, not setWidth(): the widget mixin intercepts setWidth
         // and would replace the content sizing with fixed(measured).
         ((AbstractWidgetAccessor)this).carpetGUI$setWidth(Math.max(0, measured));
         super.carpetGUI$inflate(space);
         super.setSuggestion(this.clippedSuggestion());
         return;
      }
      int desired = horizontal.inflate(available, (sizing) -> this.measuredContentWidth());
      if (available > 0 && desired > available) {
         // Fixed/fill width wider than the container: clamp to the offered
         // space for this pass, then restore the declared sizing so a
         // wider container later gets the full width back. (FlowLayout
         // also clamps, but scroll/overlay parents do not.)
         this.carpetGUI$horizontalSizing(Sizing.fixed(available));
         try {
            super.carpetGUI$inflate(space);
         } finally {
            this.carpetGUI$horizontalSizing(horizontal);
         }
         super.setSuggestion(this.clippedSuggestion());
         return;
      }
      super.carpetGUI$inflate(space);
      super.setSuggestion(this.clippedSuggestion());
   }

   /** @deprecated */
   @Deprecated(
      forRemoval = true
   )
   public void setResponder(Consumer<String> changedListener) {
      super.setResponder(changedListener);
   }

   public void drawFocusHighlight(OwoUIGraphics context, int mouseX, int mouseY, float partialTicks, float delta) {
   }

   //? if <1.21.9 {
   /*@Override
   public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
      if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_TAB) {
         // Tab moves focus (handled by the root FocusHandler); it must not
         // insert spaces into the text.
         return false;
      }
      return super.keyPressed(keyCode, scanCode, modifiers);
   }

   @Override
   public boolean carpetGUI$onKeyPress(KeyEvent input) {
      return this.keyPressed(input.key(), input.scancode(), input.modifiers());
   }
   *///?} else {
   public boolean keyPressed(KeyEvent input) {
      if (input.isCycleFocus()) {
         // Tab moves focus (handled by the root FocusHandler); it must not
         // insert spaces into the text.
         return false;
      }
      return super.keyPressed(input);
   }
   //?}

   public void updateX(int x) {
      super.carpetGUI$updateX(x);
      //? if >=1.21.6 {
      ((EditBoxAccessor)this).carpetGUI$updateTextPosition();
      //?}
   }

   public void updateY(int y) {
      super.carpetGUI$updateY(y);
      //? if >=1.21.6 {
      ((EditBoxAccessor)this).carpetGUI$updateTextPosition();
      //?}
   }

   /**
    * Kept for API compatibility, but the vanilla bordered background
    * (solid black + outline) is never re-enabled — see constructor.
    * The translucent fill is painted by VanillaWidgetComponent instead.
    */
   public void setBordered(boolean drawsBackground) {
      super.setBordered(false);
      this.showsBackground.set(false);
   }

   public EventStream<OnChanged> onChanged() {
      return this.changedEvents;
   }

   public TextBoxComponent text(String text) {
      this.setValue(text == null ? "" : text);
      //? if >=1.20.2 {
      this.moveCursorToStart(false);
      //?} else {
      /*this.moveCursorToStart();
      *///?}
      return this;
   }

   public void setFilter(Predicate<String> predicate) {
      this.filter = predicate == null ? Objects::nonNull : predicate;
   }

   public Predicate<String> getFilter() {
      return this.filter;
   }

   public void setValue(String value) {
      if (value != null && this.filter.test(value)) {
         super.setValue(value);
      }
   }

   protected CursorStyle carpetGUI$preferredCursorStyle() {
      return CursorStyle.TEXT;
   }

   public interface OnChanged {
      void onChanged(String var1);

      static EventStream<OnChanged> newStream() {
         return new EventStream<OnChanged>((subscribers) -> (value) -> {
               for(OnChanged subscriber : subscribers) {
                  subscriber.onChanged(value);
               }

            });
      }
   }
}
