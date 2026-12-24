package ml.mypals.carpetgui.ui.container;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import ml.mypals.carpetgui.ui.base.BaseParentUIComponent;
import ml.mypals.carpetgui.ui.core.HorizontalAlignment;
import ml.mypals.carpetgui.ui.core.Insets;
import ml.mypals.carpetgui.ui.core.OwoUIGraphics;
import ml.mypals.carpetgui.ui.core.ParentUIComponent;
import ml.mypals.carpetgui.ui.core.PositionedRectangle;
import ml.mypals.carpetgui.ui.core.Positioning;
import ml.mypals.carpetgui.ui.core.Size;
import ml.mypals.carpetgui.ui.core.Sizing;
import ml.mypals.carpetgui.ui.core.UIComponent;
import ml.mypals.carpetgui.ui.core.VerticalAlignment;
import ml.mypals.carpetgui.ui.util.Observable;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.apache.commons.lang3.mutable.MutableInt;
import org.jetbrains.annotations.Nullable;

public class FlowLayout extends BaseParentUIComponent {
   protected final List<UIComponent> children = new ArrayList();
   protected final List<UIComponent> childrenView;
   protected final Algorithm algorithm;
   protected Size contentSize;
   protected Observable<Integer> gap;
   protected boolean wrap;
   protected @Nullable PositionedRectangle cullingViewport;
   protected List<UIComponent> unculledChildren = List.of();

   protected FlowLayout(Sizing horizontalSizing, Sizing verticalSizing, Algorithm algorithm) {
      super(horizontalSizing, verticalSizing);
      this.childrenView = Collections.unmodifiableList(this.children);
      this.contentSize = Size.zero();
      this.gap = Observable.<Integer>of(0);
      this.algorithm = algorithm;
      this.gap.observe((integer) -> this.updateLayout());
   }

   protected int determineHorizontalContentSize(Sizing sizing) {
      return Math.max(0, this.contentSize.width() + ((Insets)this.padding.get()).horizontal());
   }

   protected int determineVerticalContentSize(Sizing sizing) {
      return Math.max(0, this.contentSize.height() + ((Insets)this.padding.get()).vertical());
   }

   public void layout(Size space) {
      this.algorithm.layout(this);
      if (this.cullingViewport != null) {
         this.unculledChildren = List.of();
      }
   }

   public FlowLayout child(UIComponent child) {
      if (child == null) {
         return this;
      }
      this.children.add(child);
      this.updateLayout();
      return this;
   }

   public FlowLayout children(Collection<? extends UIComponent> children) {
      if (children != null) {
         for (UIComponent child : children) {
            if (child != null) {
               this.children.add(child);
            }
         }
      }
      this.updateLayout();
      return this;
   }

   public FlowLayout child(int index, UIComponent child) {
      if (child == null) {
         return this;
      }
      this.children.add(Math.max(0, Math.min(index, this.children.size())), child);
      this.updateLayout();
      return this;
   }

   public FlowLayout children(int index, Collection<? extends UIComponent> children) {
      if (children != null) {
         ArrayList<UIComponent> toAdd = new ArrayList<>();
         for (UIComponent child : children) {
            if (child != null) {
               toAdd.add(child);
            }
         }
         this.children.addAll(Math.max(0, Math.min(index, this.children.size())), toAdd);
      }
      this.updateLayout();
      return this;
   }

   public FlowLayout removeChild(UIComponent child) {
      if (this.children.remove(child)) {
         child.carpetGUI$dismount(UIComponent.DismountReason.REMOVED);
         this.updateLayout();
      }

      return this;
   }

   public FlowLayout clearChildren() {
      for(UIComponent child : new ArrayList<>(this.children)) {
         if (child != null) {
            child.carpetGUI$dismount(UIComponent.DismountReason.REMOVED);
         }
      }

      this.children.clear();
      this.updateLayout();
      return this;
   }

   public List<UIComponent> children() {
      return this.childrenView;
   }

   /** Replaces all children and recalculates the layout once instead of once per mutation. */
   public FlowLayout replaceChildren(Collection<? extends UIComponent> newChildren) {
      for(UIComponent child : new ArrayList<>(this.children)) {
         if (child != null) {
            child.carpetGUI$dismount(UIComponent.DismountReason.REMOVED);
         }
      }

      this.children.clear();
      if (newChildren != null) {
         for (UIComponent child : newChildren) {
            if (child != null) {
               this.children.add(child);
            }
         }
      }
      this.updateLayout();
      return this;
   }

   public FlowLayout gap(int gap) {
      this.gap.set(Math.max(0, gap));
      return this;
   }

   public int gap() {
      return (Integer)this.gap.get();
   }

   /**
    * Horizontal flows only: when the children are wider than the container,
    * wrap them onto additional rows instead of shrinking/clipping them.
    * The content height then covers every row (rows + gaps), so a
    * content-height button group grows downward. A single child wider than
    * the container is clamped to the container width. No-op for vertical
    * flows. Pair with {@code Sizing.content()} height (or a scroll parent)
    * so the extra rows have somewhere to go.
    */
   public FlowLayout wrap(boolean wrap) {
      if (this.wrap != wrap) {
         this.wrap = wrap;
         this.updateLayout();
      }
      return this;
   }

   public boolean wrap() {
      return this.wrap;
   }

   public FlowLayout cullOutside(@Nullable PositionedRectangle viewport) {
      this.cullingViewport = viewport;
      this.unculledChildren = List.of();
      return this;
   }

   private static boolean overlaps(UIComponent child, int minY, int maxY, PositionedRectangle viewport) {
      return child.carpetGUI$y() < maxY && child.carpetGUI$y() + child.carpetGUI$height() > minY
         && child.carpetGUI$x() < viewport.carpetGUI$x() + viewport.carpetGUI$width() && child.carpetGUI$x() + child.carpetGUI$width() > viewport.carpetGUI$x();
   }

   protected void updateChildren(float delta, int mouseX, int mouseY) {
      PositionedRectangle viewport = this.cullingViewport;
      if (viewport == null) {
         super.updateChildren(delta, mouseX, mouseY);
         return;
      }

      int height = viewport.carpetGUI$height();
      int minY = viewport.carpetGUI$y() - height;
      int maxY = viewport.carpetGUI$y() + height * 2;
      List<UIComponent> previous = this.unculledChildren;
      List<UIComponent> current = new ArrayList<>();
      for(int i = 0; i < this.children.size(); ++i) {
         UIComponent child = this.children.get(i);
         if (overlaps(child, minY, maxY, viewport)) {
            child.carpetGUI$update(delta, mouseX, mouseY);
            current.add(child);
         }
      }

      for(UIComponent child : previous) {
         if (!current.contains(child)) {
            child.carpetGUI$update(delta, Integer.MIN_VALUE, Integer.MIN_VALUE);
         }
      }

      this.unculledChildren = current;
   }

   public @Nullable UIComponent childAt(int x, int y) {
      if (this.cullingViewport == null) {
         return super.childAt(x, y);
      }
      // Culled layouts keep a margin of unculled children for smooth
      // scrolling; those outside the viewport are not visible and must not
      // be hit-tested (hover, cursor, click focus).
      PositionedRectangle viewport = this.cullingViewport;
      if (x < viewport.carpetGUI$x() || x >= viewport.carpetGUI$x() + viewport.carpetGUI$width()
            || y < viewport.carpetGUI$y() || y >= viewport.carpetGUI$y() + viewport.carpetGUI$height()) {
         return null;
      }

      for(int i = this.unculledChildren.size() - 1; i >= 0; --i) {
         UIComponent child = this.unculledChildren.get(i);
         if (child.carpetGUI$isInBoundingBox((double)x, (double)y)) {
            return child instanceof ParentUIComponent parent ? parent.childAt(x, y) : child;
         }
      }

      return this.carpetGUI$isInBoundingBox((double)x, (double)y) ? this : null;
   }

   public void forEachDescendantWhere(Consumer<UIComponent> action, Predicate<UIComponent> condition) {
      if (this.cullingViewport == null) {
         super.forEachDescendantWhere(action, condition);
         return;
      }

      action.accept(this);
      for(UIComponent child : this.unculledChildren) {
         if (condition.test(child)) {
            if (child instanceof ParentUIComponent parent) {
               parent.forEachDescendantWhere(action, condition);
            } else {
               action.accept(child);
            }
         }
      }
   }

   public void carpetGUI$draw(OwoUIGraphics graphics, int mouseX, int mouseY, float partialTicks, float delta) {
      super.carpetGUI$draw(graphics, mouseX, mouseY, partialTicks, delta);
      PositionedRectangle viewport = this.cullingViewport;
      if (viewport == null) {
         this.drawChildren(graphics, mouseX, mouseY, partialTicks, delta, this.children);
         return;
      }

      int minY = viewport.carpetGUI$y();
      int maxY = minY + viewport.carpetGUI$height();
      List<UIComponent> visible = new ArrayList<>();
      for(int i = 0; i < this.children.size(); ++i) {
         UIComponent child = this.children.get(i);
         if (overlaps(child, minY, maxY, viewport)) {
            visible.add(child);
         }
      }

      this.drawChildren(graphics, mouseX, mouseY, partialTicks, delta, visible);
   }

   public MutableComponent carpetGUI$inspectorDescriptor() {
      MutableComponent descriptor = super.carpetGUI$inspectorDescriptor();
      return this.gap() == 0 ? descriptor : descriptor.append(Component.literal(" [" + this.gap() + "]"));
   }

   public MutableComponent inspectorDescriptor() {
      return this.carpetGUI$inspectorDescriptor();
   }

   /** Layout-positioned children (absolute/relative children opt out of flow). */
   private static List<UIComponent> flowChildren(FlowLayout container) {
      List<UIComponent> flow = new ArrayList<>();
      for (UIComponent child : new ArrayList<>(container.children)) {
         if (child != null
               && ((Positioning)child.carpetGUI$positioning().get()).type == Positioning.Type.LAYOUT) {
            flow.add(child);
         }
      }
      return flow;
   }

   /**
    * Re-inflates a child at an exact pixel width (full width including
    * margins), then restores its declared sizing. The width field keeps the
    * clamped value until the next layout pass, which re-measures from the
    * declared sizing and clamps again — so resizing wider restores the
    * natural size. Must run while the child is dismounted (during the
    * parent's layout pass) so restoring the sizing does not retrigger
    * layout. The offered space width is nudged when it would otherwise
    * equal the previous space, because parent components skip re-layout
    * when the space is unchanged and they are not dirty.
    */
   private static void capChildWidth(UIComponent child, int maxFullWidth, Size childSpace) {
      Insets margins = (Insets)child.carpetGUI$margins().get();
      int target = Math.max(0, maxFullWidth - margins.horizontal());
      if (child.carpetGUI$width() <= target) {
         return;
      }
      Sizing original = (Sizing)child.carpetGUI$horizontalSizing().get();
      child.carpetGUI$horizontalSizing(Sizing.fixed(target));
      int spaceWidth = target + margins.horizontal();
      if (spaceWidth == childSpace.width()) {
         spaceWidth = Math.max(0, spaceWidth - 1);
      }
      child.carpetGUI$inflate(Size.of(spaceWidth, childSpace.height()));
      child.carpetGUI$horizontalSizing(original);
   }

   /**
    * Shrinks flow children so their total width (plus gaps) fits
    * {@code available}. Flexible children (fill/content sizing) shrink
    * first, proportionally to how much they can give up above their sizing
    * minimum; fixed children (icons, fixed buttons) only shrink if the
    * flexible ones cannot absorb the overflow. Without this, an over-wide
    * row was merely scissored/clipped and center alignment pushed the
    * first children off the left edge.
    */
   private static void shrinkToFit(List<UIComponent> flow, int available, int gap, Size childSpace) {
      int total = 0;
      for (UIComponent child : flow) {
         total += child.carpetGUI$fullSize().width();
      }
      if (!flow.isEmpty()) {
         total += gap * (flow.size() - 1);
      }
      int overflow = total - available;
      if (overflow <= 0) {
         return;
      }
      for (int phase = 0; phase < 2 && overflow > 0; phase++) {
         List<UIComponent> candidates = new ArrayList<>();
         List<Integer> shrinkable = new ArrayList<>();
         int totalShrinkable = 0;
         for (UIComponent child : flow) {
            Sizing sizing = (Sizing)child.carpetGUI$horizontalSizing().get();
            boolean flexible = sizing.method != Sizing.Method.FIXED;
            if (flexible != (phase == 0)) {
               continue;
            }
            Insets margins = (Insets)child.carpetGUI$margins().get();
            int floor = phase == 0
               ? Math.min(child.carpetGUI$fullSize().width(), sizing.minValue + margins.horizontal())
               : margins.horizontal();
            int canShrink = Math.max(0, child.carpetGUI$fullSize().width() - floor);
            if (canShrink > 0) {
               candidates.add(child);
               shrinkable.add(canShrink);
               totalShrinkable += canShrink;
            }
         }
         if (totalShrinkable == 0) {
            continue;
         }
         int toShrink = Math.min(overflow, totalShrinkable);
         int assigned = 0;
         for (int i = 0; i < candidates.size(); i++) {
            int share = i == candidates.size() - 1
               ? toShrink - assigned
               : (int)Math.round((double)toShrink * (double)shrinkable.get(i) / (double)totalShrinkable);
            share = Math.max(0, Math.min(shrinkable.get(i), share));
            assigned += share;
            if (share > 0) {
               UIComponent child = candidates.get(i);
               capChildWidth(child, child.carpetGUI$fullSize().width() - share, childSpace);
            }
         }
         overflow -= assigned;
      }
   }

   @FunctionalInterface
   public interface Algorithm {
      Algorithm HORIZONTAL = (container) -> {
         Insets padding = (Insets)container.padding.get();
         Size childSpace = container.calculateChildSpace(container.space);
         new ArrayList<>(container.children).forEach((child) -> { if (child != null) child.carpetGUI$inflate(childSpace); });
         List<UIComponent> flow = flowChildren(container);
         int available = childSpace.width();
         boolean wrapping = container.wrap && available > 0;
         if (available > 0 && wrapping) {
            // A single child wider than the row is clamped to the row;
            // the rest wrap instead of shrinking.
            for (UIComponent child : flow) {
               capChildWidth(child, available, childSpace);
            }
         } else if (available > 0 && !container.allowOverflow) {
            // Over-wide rows shrink to fit (flexible children first) so
            // nothing is drawn or clicked outside the container. Containers
            // that explicitly allow overflow (flyouts) keep the old behavior.
            // available == 0 means the parent space is not known yet; keep
            // natural sizes so content measurement can still converge.
            shrinkToFit(flow, available, container.gap(), childSpace);
         }

         // Assign each flow child a row and an offset within that row.
         Map<UIComponent, int[]> offsets = new IdentityHashMap<>();
         List<Integer> rowWidths = new ArrayList<>();
         List<Integer> rowHeights = new ArrayList<>();
         int rowX = 0;
         int rowY = 0;
         int rowHeight = 0;
         for (UIComponent child : flow) {
            Size childSize = child.carpetGUI$fullSize();
            if (wrapping && rowX > 0 && rowX + childSize.width() > available) {
               rowWidths.add(rowX - container.gap());
               rowHeights.add(rowHeight);
               rowY += rowHeight + container.gap();
               rowX = 0;
               rowHeight = 0;
            }
            offsets.put(child, new int[]{rowX, rowY, rowWidths.size()});
            rowX += childSize.width() + container.gap();
            rowHeight = Math.max(rowHeight, childSize.height());
         }
         if (!flow.isEmpty()) {
            rowWidths.add(rowX - container.gap());
            rowHeights.add(rowHeight);
         }
         int layoutWidth = 0;
         int layoutHeight = 0;
         for (int i = 0; i < rowWidths.size(); i++) {
            layoutWidth = Math.max(layoutWidth, rowWidths.get(i));
            layoutHeight += rowHeights.get(i) + (i > 0 ? container.gap() : 0);
         }

         ArrayList<UIComponent> layout = new ArrayList();
         Objects.requireNonNull(container);
         MountingHelper mountState = MountingHelper.mountEarly((x$0, x$1) -> container.mountChild(x$0, x$1), container.children, (child) -> {
            layout.add(child);
            int[] offset = offsets.getOrDefault(child, new int[]{0, 0, 0});
            child.carpetGUI$mount(container,
               container.x + padding.left() + ((Insets)child.carpetGUI$margins().get()).left() + offset[0],
               container.y + padding.top() + ((Insets)child.carpetGUI$margins().get()).top() + offset[1]);
         });
         container.contentSize = Size.of(Math.max(0, layoutWidth), Math.max(0, layoutHeight));
         container.applySizing();
         int innerWidth = container.width - padding.horizontal();
         int innerHeight = container.height - padding.vertical();
         for (UIComponent component : layout) {
            int[] offset = offsets.getOrDefault(component, new int[]{0, 0, 0});
            int row = Math.min(offset[2], Math.max(0, rowWidths.size() - 1));
            if (container.horizontalAlignment() != HorizontalAlignment.LEFT && !rowWidths.isEmpty()) {
               int rowWidth = rowWidths.get(row);
               int shift = container.horizontalAlignment() == HorizontalAlignment.CENTER
                  ? Math.max(0, (innerWidth - rowWidth) / 2)
                  : Math.max(0, innerWidth - rowWidth);
               if (shift != 0) {
                  component.carpetGUI$updateX(component.carpetGUI$baseX() + shift);
               }
            }
            if (container.verticalAlignment() != VerticalAlignment.TOP && !rowHeights.isEmpty()) {
               // Align within the child's row; a single row in a taller
               // container keeps the old align-within-container behavior,
               // multi-row blocks align as a block plus within-row offset.
               int withinRow = container.verticalAlignment().align(
                  component.carpetGUI$fullSize().height(), rowHeights.get(row));
               int blockShift = rowHeights.size() == 1
                  ? container.verticalAlignment().align(rowHeights.get(row), innerHeight)
                  : Math.max(0, container.verticalAlignment().align(layoutHeight, innerHeight));
               int shift = Math.max(0, withinRow) + Math.max(0, blockShift);
               if (shift != 0) {
                  component.carpetGUI$updateY(component.carpetGUI$baseY() + shift);
               }
            }
         }

         mountState.mountLate();
      };

      Algorithm VERTICAL = (container) -> {
         MutableInt layoutHeight = new MutableInt(0);
         MutableInt layoutWidth = new MutableInt(0);
         ArrayList<UIComponent> layout = new ArrayList();
         Insets padding = (Insets)container.padding.get();
         Size childSpace = container.calculateChildSpace(container.space);
         new ArrayList<>(container.children).forEach((child) -> { if (child != null) child.carpetGUI$inflate(childSpace); });
         if (childSpace.width() > 0 && !container.allowOverflow) {
            // A child wider than the column is clamped to the column width
            // (its own layout then reflows/truncates inside that width)
            // instead of being scissored with its right side unreachable.
            // Height overflow is untouched: vertical scrolling/clipping
            // owns that axis. available == 0 = parent space unknown yet.
            for (UIComponent child : flowChildren(container)) {
               capChildWidth(child, childSpace.width(), childSpace);
            }
         }
         Objects.requireNonNull(container);
         MountingHelper mountState = MountingHelper.mountEarly((x$0, x$1) -> container.mountChild(x$0, x$1), container.children, (child) -> {
            layout.add(child);
            child.carpetGUI$mount(container, container.x + padding.left() + ((Insets)child.carpetGUI$margins().get()).left(), container.y + padding.top() + ((Insets)child.carpetGUI$margins().get()).top() + layoutHeight.intValue());
            Size childSize = child.carpetGUI$fullSize();
            layoutHeight.add(childSize.height() + container.gap());
            if (childSize.width() > layoutWidth.intValue()) {
               layoutWidth.setValue(childSize.width());
            }
         });
         if (!layout.isEmpty()) {
            layoutHeight.subtract(container.gap());
         }
         container.contentSize = Size.of(Math.max(0, layoutWidth.intValue()), Math.max(0, layoutHeight.intValue()));
         container.applySizing();
         if (container.horizontalAlignment() != HorizontalAlignment.LEFT) {
            for(UIComponent component : layout) {
               component.carpetGUI$updateX(component.carpetGUI$baseX() + container.horizontalAlignment().align(component.carpetGUI$fullSize().width(), container.width - padding.horizontal()));
            }
         }

         if (container.verticalAlignment() != VerticalAlignment.TOP) {
            for(UIComponent component : layout) {
               if (container.verticalAlignment() == VerticalAlignment.CENTER) {
                  component.carpetGUI$updateY(component.carpetGUI$baseY() + (container.height - padding.vertical() - layoutHeight.intValue()) / 2);
               } else {
                  component.carpetGUI$updateY(component.carpetGUI$baseY() + (container.height - padding.vertical() - layoutHeight.intValue()));
               }
            }
         }

         mountState.mountLate();
      };

      void layout(FlowLayout var1);
   }

   public static class MountingHelper {
      protected final ComponentSink sink;
      protected final List<UIComponent> lateChildren;

      protected MountingHelper(ComponentSink sink, List<UIComponent> children) {
         this.sink = sink;
         this.lateChildren = children;
      }

      public static MountingHelper mountEarly(ComponentSink sink, List<UIComponent> children, java.util.function.Consumer<UIComponent> layoutFunc) {
         ArrayList<UIComponent> lateChildren = new ArrayList<>();
         for(UIComponent child : new ArrayList<>(children)) {
            if (child == null) {
               continue;
            }
            if (!((ml.mypals.carpetgui.ui.core.Positioning)child.carpetGUI$positioning().get()).isRelative()) {
               sink.accept(child, layoutFunc);
            } else {
               lateChildren.add(child);
            }
         }
         return new MountingHelper(sink, lateChildren);
      }

      public void mountLate() {
         for(UIComponent child : new ArrayList<>(this.lateChildren)) {
            this.sink.accept(child, (component) -> {
               throw new IllegalStateException("A layout-positioned child was mounted late");
            });
         }
         this.lateChildren.clear();
      }

      @FunctionalInterface
      public interface ComponentSink {
         void accept(UIComponent child, java.util.function.Consumer<UIComponent> layoutFunc);
      }
   }
}
