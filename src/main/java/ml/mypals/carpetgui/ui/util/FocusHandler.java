package ml.mypals.carpetgui.ui.util;

import java.util.ArrayList;
import ml.mypals.carpetgui.ui.core.ParentUIComponent;
import ml.mypals.carpetgui.ui.core.UIComponent;
import org.jetbrains.annotations.Nullable;

public class FocusHandler {
   protected final ParentUIComponent root;
   protected @Nullable UIComponent focused = null;
   protected UIComponent.@Nullable FocusSource lastFocusSource = null;

   public FocusHandler(ParentUIComponent root) {
      this.root = root;
   }

   public void updateClickFocus(double mouseX, double mouseY) {
      UIComponent clicked = this.root.childAt((int)mouseX, (int)mouseY);
      this.focus(clicked != null && clicked.carpetGUI$canFocus(UIComponent.FocusSource.MOUSE_CLICK) ? clicked : null, UIComponent.FocusSource.MOUSE_CLICK);
   }

   public @Nullable UIComponent focused() {
      this.validateFocused();
      return this.focused;
   }

   /** Drops focus pointing at a component that is no longer in the tree. */
   public void validateFocused() {
      if (this.focused != null && !this.isInTree(this.focused)) {
         UIComponent stale = this.focused;
         this.focused = null;
         this.lastFocusSource = null;
         stale.carpetGUI$onFocusLost();
      }
   }

   private boolean isInTree(UIComponent component) {
      UIComponent current = component;
      while (current != null) {
         if (current == this.root) {
            return true;
         }
         current = current.carpetGUI$parent();
      }
      return false;
   }

   /**
    * A component is focusable-by-keyboard only if it is in the tree, has a
    * non-empty box and intersects every clipping ancestor, so Tab cannot
    * land on rows scrolled out of a ScrollContainer or culled children.
    */
   private boolean isEffectivelyVisible(UIComponent component) {
      if (component == null || component.carpetGUI$width() <= 0 || component.carpetGUI$height() <= 0 || !this.isInTree(component)) {
         return false;
      }
      ParentUIComponent ancestor = component.carpetGUI$parent();
      while (ancestor != null) {
         if (!ancestor.allowOverflow()
               && (component.carpetGUI$x() + component.carpetGUI$width() <= ancestor.carpetGUI$x()
                  || component.carpetGUI$x() >= ancestor.carpetGUI$x() + ancestor.carpetGUI$width()
                  || component.carpetGUI$y() + component.carpetGUI$height() <= ancestor.carpetGUI$y()
                  || component.carpetGUI$y() >= ancestor.carpetGUI$y() + ancestor.carpetGUI$height())) {
            return false;
         }
         ancestor = ancestor.carpetGUI$parent();
      }
      return true;
   }

   private ArrayList<UIComponent> focusableChildren() {
      ArrayList<UIComponent> allChildren = new ArrayList<>();
      this.root.collectDescendants(allChildren);
      allChildren.removeIf((component) -> !component.carpetGUI$canFocus(UIComponent.FocusSource.KEYBOARD_CYCLE) || !this.isEffectivelyVisible(component));
      return allChildren;
   }

   public UIComponent.FocusSource lastFocusSource() {
      return this.lastFocusSource;
   }

   public void cycle(boolean forwards) {
      this.validateFocused();
      ArrayList<UIComponent> allChildren = this.focusableChildren();
      if (!allChildren.isEmpty()) {
         int currentIndex = this.focused == null ? -1 : allChildren.indexOf(this.focused);
         int newIndex = currentIndex < 0 ? (forwards ? 0 : allChildren.size() - 1) : currentIndex + (forwards ? 1 : -1);
         if (newIndex >= allChildren.size()) {
            newIndex -= allChildren.size();
         }

         if (newIndex < 0) {
            newIndex += allChildren.size();
         }

         this.focus((UIComponent)allChildren.get(newIndex), UIComponent.FocusSource.KEYBOARD_CYCLE);
      }
   }

   public void moveFocus(int keyCode) {
      this.validateFocused();
      if (this.focused != null) {
         ArrayList<UIComponent> allChildren = this.focusableChildren();
         if (!allChildren.isEmpty()) {
            UIComponent closest = this.focused;
            switch (keyCode) {
               case 262: {
                  int closestX = Integer.MAX_VALUE;
                  int closestY = Integer.MAX_VALUE;

                  for(UIComponent child : allChildren) {
                     if (child != this.focused && child.carpetGUI$x() >= this.focused.carpetGUI$x() + this.focused.carpetGUI$width() && child.carpetGUI$x() <= closestX && Math.abs(child.carpetGUI$y() - this.focused.carpetGUI$y()) <= closestY) {
                        closest = child;
                        closestX = child.carpetGUI$x();
                        closestY = Math.abs(child.carpetGUI$y() - this.focused.carpetGUI$y());
                     }
                  }
                  break;
               }
               case 263: {
                  int closestX = 0;
                  int closestY = Integer.MAX_VALUE;

                  for(UIComponent child : allChildren) {
                     if (child != this.focused && child.carpetGUI$x() + child.carpetGUI$width() <= this.focused.carpetGUI$x() && child.carpetGUI$x() + child.carpetGUI$width() >= closestX && Math.abs(child.carpetGUI$y() - this.focused.carpetGUI$y()) <= closestY) {
                        closest = child;
                        closestX = child.carpetGUI$x() + child.carpetGUI$width();
                        closestY = Math.abs(child.carpetGUI$y() - this.focused.carpetGUI$y());
                     }
                  }
                  break;
               }
               case 264: {
                  int closestX = Integer.MAX_VALUE;
                  int closestY = Integer.MAX_VALUE;

                  for(UIComponent child : allChildren) {
                     if (child != this.focused && child.carpetGUI$y() >= this.focused.carpetGUI$y() + this.focused.carpetGUI$height() && child.carpetGUI$y() + child.carpetGUI$height() <= closestY && Math.abs(child.carpetGUI$x() - this.focused.carpetGUI$x()) <= closestX) {
                        closest = child;
                        closestX = Math.abs(child.carpetGUI$x() - this.focused.carpetGUI$x());
                        closestY = child.carpetGUI$y() + child.carpetGUI$height();
                     }
                  }
                  break;
               }
               case 265: {
                  int closestX = Integer.MAX_VALUE;
                  int closestY = 0;

                  for(UIComponent child : allChildren) {
                     if (child != this.focused && child.carpetGUI$y() + child.carpetGUI$height() <= this.focused.carpetGUI$y() && child.carpetGUI$y() + child.carpetGUI$height() >= closestY && Math.abs(child.carpetGUI$x() - this.focused.carpetGUI$x()) <= closestX) {
                        closest = child;
                        closestX = Math.abs(child.carpetGUI$x() - this.focused.carpetGUI$x());
                        closestY = child.carpetGUI$y() + child.carpetGUI$height();
                     }
                  }
                  break;
               }
            }

            this.focus(closest, UIComponent.FocusSource.KEYBOARD_CYCLE);
         }
      }
   }

   public void focus(@Nullable UIComponent component, UIComponent.FocusSource source) {
      if (component != null && !this.isInTree(component)) {
         component = null;
      }
      if (this.focused == component) {
         if (component != null) {
            this.lastFocusSource = source;
         }
         return;
      }
      {
         if (this.focused != null) {
            this.focused.carpetGUI$onFocusLost();
         }

         if ((this.focused = component) != null) {
            this.focused.carpetGUI$onFocusGained(source);
            this.lastFocusSource = source;
         } else {
            this.lastFocusSource = null;
         }
      }

   }
}
