package ml.mypals.carpetgui.ui.component;

import ml.mypals.carpetgui.ui.theme.UITheme;
import java.util.function.Consumer;
import ml.mypals.carpetgui.ui.UI;
import ml.mypals.carpetgui.ui.container.FlowLayout;
import ml.mypals.carpetgui.ui.container.UIContainers;
import ml.mypals.carpetgui.ui.core.CursorStyle;
import ml.mypals.carpetgui.ui.core.Insets;
import ml.mypals.carpetgui.ui.core.OwoUIGraphics;
import ml.mypals.carpetgui.ui.core.ParentUIComponent;
import ml.mypals.carpetgui.ui.core.Positioning;
import ml.mypals.carpetgui.ui.core.Size;
import ml.mypals.carpetgui.ui.core.Sizing;
import ml.mypals.carpetgui.ui.core.Surface;
import ml.mypals.carpetgui.ui.core.UIComponent;
//? if >=1.21.9 {
import net.minecraft.client.input.MouseButtonEvent;
//?} else {
/*import ml.mypals.carpetgui.compat.input.MouseButtonEvent;
*///?}
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public class DropdownComponent extends FlowLayout {
   protected final FlowLayout entries;
   /** Declared entries sizing from construction; layout resolves it per-space. */
   protected final Sizing entriesSizing;
   protected boolean closeWhenNotHovered = false;
   protected int maxWidth = Integer.MAX_VALUE;
   protected int clampedWidth = Integer.MAX_VALUE;
   protected int clampedHeight = Integer.MAX_VALUE;

   protected DropdownComponent(Sizing horizontalSizing) {
      super(Sizing.content(), Sizing.content(), FlowLayout.Algorithm.HORIZONTAL);
      this.entriesSizing = horizontalSizing == null ? Sizing.content() : horizontalSizing;
      this.entries = UIContainers.verticalFlow(this.entriesSizing, Sizing.content());
      this.entries.padding(Insets.of(1));
      this.entries.allowOverflow(true);
      this.entries.surface(UITheme.flyout());
      this.child(this.entries);
   }

   public ParentUIComponent surface(Surface surface) {
      this.entries.surface(surface);
      return this;
   }

   public void carpetGUI$draw(OwoUIGraphics graphics, int mouseX, int mouseY, float partialTicks, float delta) {
      super.carpetGUI$draw(graphics, mouseX, mouseY, partialTicks, delta);
      if (this.closeWhenNotHovered && !this.carpetGUI$isInBoundingBox((double)mouseX, (double)mouseY)) {
         // Clear the flag before queueing so draw does not queue the same
         // removal every frame until the queue drains.
         this.closeWhenNotHovered(false);
         ParentUIComponent parent = this.parent;
         if (parent != null) {
            this.queue(() -> {
               if (this.parent == parent) {
                  parent.removeChild(this);
               }
            });
         }
      }
   }

   /** Upper bound for the expanded list width, in layout pixels. */
   public DropdownComponent maxWidth(int maxWidth) {
      int clamped = Math.max(0, maxWidth);
      if (this.maxWidth != clamped) {
         this.maxWidth = clamped;
         this.updateLayout();
      }
      return this;
   }

   public int maxWidth() {
      return this.maxWidth;
   }

   /** Widest entry text plus entry margins and list padding. */
   protected int measureEntriesWidth() {
      int widest = 0;
      for (UIComponent entry : this.entries.children()) {
         if (entry instanceof Button button) {
            int entryWidth = Minecraft.getInstance().font.width(button.text().getString())
               + ((Insets)entry.carpetGUI$margins().get()).horizontal();
            widest = Math.max(widest, entryWidth);
         }
      }
      return widest + ((Insets)this.entries.padding().get()).horizontal();
   }

   protected void applySizing() {
      super.applySizing();
      // The declared sizing (e.g. fixed(triggerWidth)) is re-applied by
      // inflate after layout; keep the screen-clamped size layout chose.
      this.width = Math.min(this.width, this.clampedWidth);
      this.height = Math.min(this.height, this.clampedHeight);
   }

   public void layout(Size space) {
      // Expanded width follows, in order: this component's own sizing
      // (callers set fixed(triggerWidth) when opening), the entries sizing
      // given at construction (fill = follow the container), or the widest
      // entry text. Whatever the source, it is clamped to the space the
      // parent offers (the screen, when mounted on the root) and to
      // maxWidth, and an absolutely positioned list is shifted left so it
      // does not run off the right edge.
      int available = Math.max(0, space.width() - ((Insets)this.margins.get()).horizontal());
      Sizing selfSizing = (Sizing)this.horizontalSizing.get();
      int desired;
      if (!selfSizing.isContent()) {
         desired = selfSizing.inflate(available, (s) -> this.measureEntriesWidth());
      } else if (!this.entriesSizing.isContent()) {
         desired = this.entriesSizing.inflate(available, (s) -> this.measureEntriesWidth());
      } else {
         desired = this.measureEntriesWidth();
      }
      desired = Math.max(0, Math.min(desired, Math.min(this.maxWidth, available)));
      this.clampedWidth = desired;
      this.clampedHeight = Integer.MAX_VALUE;
      this.entries.sizing(Sizing.fixed(desired), Sizing.content());
      int entryWidth = desired - ((Insets)this.entries.padding().get()).horizontal();
      for (UIComponent entry : this.entries.children()) {
         if (entry instanceof ResizeableComponent sizeable) {
            sizeable.setWidth(entryWidth - ((Insets)entry.carpetGUI$margins().get()).horizontal());
         }
      }
      Positioning positioning = (Positioning)this.positioning.get();
      if (positioning.type == Positioning.Type.ABSOLUTE && available > 0) {
         int maxX = Math.max(0, available - desired);
         int clampedX = Math.max(0, Math.min(positioning.x, maxX));
         if (clampedX != positioning.x) {
            this.carpetGUI$positioning(Positioning.absolute(clampedX, positioning.y));
         }
      }

      super.layout(space);

      // Content sizing shrank each entry to its (truncated) text width
      // during inflate; restore the full list width for hover/click area.
      for (UIComponent entry : this.entries.children()) {
         if (entry instanceof ResizeableComponent sizeable) {
            sizeable.setWidth(entryWidth - ((Insets)entry.carpetGUI$margins().get()).horizontal());
         }
      }

      // Keep the list on screen vertically too: shift up when it fits,
      // otherwise pin to the top and cap the height to the offered space.
      positioning = (Positioning)this.positioning.get();
      if (positioning.type == Positioning.Type.ABSOLUTE && space.height() > 0
            && positioning.y + this.height > space.height()) {
         int clampedY = Math.max(0, space.height() - this.height);
         if (this.height > space.height()) {
            this.clampedHeight = space.height();
            this.height = space.height();
         }
         if (clampedY != positioning.y) {
            this.carpetGUI$positioning(Positioning.absolute(positioning.x, clampedY));
         }
      }
   }

   public DropdownComponent button(Component text, Consumer<DropdownComponent> onClick) {
      this.entries.child((new Button(this, text, onClick)).carpetGUI$margins(Insets.of(2)));
      return this;
   }

   public FlowLayout removeChild(UIComponent child) {
      if (child == this.entries) {
         this.closeWhenNotHovered(false);
         ParentUIComponent parent = this.parent;
         if (parent != null) {
            this.queue(() -> {
               if (this.parent == parent) {
                  parent.removeChild(this);
               }
            });
         }
      }

      return super.removeChild(child);
   }

   public DropdownComponent closeWhenNotHovered(boolean closeWhenNotHovered) {
      this.closeWhenNotHovered = closeWhenNotHovered;
      return this;
   }

   public boolean closeWhenNotHovered() {
      return this.closeWhenNotHovered;
   }

   protected static class Button extends LabelComponent implements ResizeableComponent {
      protected final DropdownComponent parentDropdown;
      protected Consumer<DropdownComponent> onClick;

      protected Button(DropdownComponent parentDropdown, Component text, Consumer<DropdownComponent> onClick) {
         super(text);
         this.onClick = onClick;
         this.parentDropdown = parentDropdown;
         this.carpetGUI$margins(Insets.vertical(1));
         this.carpetGUI$cursorStyle(CursorStyle.HAND);
         // Entries ellipsize to the list width instead of wrapping or
         // drawing past the flyout edge.
         this.truncate(true);
      }

      public void setWidth(int width) {
         this.width = Math.max(0, width);
         if (this.maxWidth() != Math.max(1, this.width)) {
            this.maxWidth(Math.max(1, this.width));
         }
      }

      public boolean carpetGUI$onMouseDown(MouseButtonEvent click, boolean doubled) {
         if (click.button() != 0) {
            return super.carpetGUI$onMouseDown(click, doubled);
         }
         super.carpetGUI$onMouseDown(click, doubled);
         if (this.onClick != null) {
            this.onClick.accept(this.parentDropdown);
         }
         this.playInteractionSound();
         return true;
      }

      public void carpetGUI$draw(OwoUIGraphics graphics, int mouseX, int mouseY, float partialTicks, float delta) {
         if (this.carpetGUI$isInBoundingBox((double)mouseX, (double)mouseY)) {
            Insets margins = (Insets)this.margins.get();
            graphics.fill(this.x - margins.left(), this.y - margins.top(), this.x + this.width + margins.right(), this.y + this.height + margins.bottom(), UITheme.BG_HOVER);
         }

         super.carpetGUI$draw(graphics, mouseX, mouseY, partialTicks, delta);
      }

      protected void playInteractionSound() {
         UI.Sounds.playButtonSound();
      }
   }

   protected interface ResizeableComponent {
      void setWidth(int var1);
   }
}
