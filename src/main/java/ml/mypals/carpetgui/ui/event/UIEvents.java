package ml.mypals.carpetgui.ui.event;

import ml.mypals.carpetgui.ui.core.UIComponent;
import ml.mypals.carpetgui.ui.util.EventStream;
//? if >=1.21.9 {
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
//?} else {
/*import ml.mypals.carpetgui.compat.input.CharacterEvent;
import ml.mypals.carpetgui.compat.input.KeyEvent;
import ml.mypals.carpetgui.compat.input.MouseButtonEvent;
*///?}

public final class UIEvents {
   private UIEvents() {
   }

   @FunctionalInterface
   public interface MouseDown {
      boolean onMouseDown(MouseButtonEvent click, boolean doubled);

      static EventStream<MouseDown> newStream() {
         return new EventStream<>((subscribers) -> (click, doubled) -> {
            for (MouseDown subscriber : subscribers) {
               if (subscriber != null && subscriber.onMouseDown(click, doubled)) {
                  return true;
               }
            }
            return false;
         });
      }
   }

   @FunctionalInterface
   public interface MouseUp {
      boolean onMouseUp(MouseButtonEvent click);

      static EventStream<MouseUp> newStream() {
         return new EventStream<>((subscribers) -> (click) -> {
            for (MouseUp subscriber : subscribers) {
               if (subscriber != null && subscriber.onMouseUp(click)) {
                  return true;
               }
            }
            return false;
         });
      }
   }

   @FunctionalInterface
   public interface MouseScroll {
      boolean onMouseScroll(double mouseX, double mouseY, double amount);

      static EventStream<MouseScroll> newStream() {
         return new EventStream<>((subscribers) -> (mouseX, mouseY, amount) -> {
            for (MouseScroll subscriber : subscribers) {
               if (subscriber != null && subscriber.onMouseScroll(mouseX, mouseY, amount)) {
                  return true;
               }
            }
            return false;
         });
      }
   }

   @FunctionalInterface
   public interface MouseDrag {
      boolean onMouseDrag(MouseButtonEvent click, double deltaX, double deltaY);

      static EventStream<MouseDrag> newStream() {
         return new EventStream<>((subscribers) -> (click, deltaX, deltaY) -> {
            for (MouseDrag subscriber : subscribers) {
               if (subscriber != null && subscriber.onMouseDrag(click, deltaX, deltaY)) {
                  return true;
               }
            }
            return false;
         });
      }
   }

   @FunctionalInterface
   public interface KeyPress {
      boolean onKeyPress(KeyEvent event);

      static EventStream<KeyPress> newStream() {
         return new EventStream<>((subscribers) -> (input) -> {
            for (KeyPress subscriber : subscribers) {
               if (subscriber != null && subscriber.onKeyPress(input)) {
                  return true;
               }
            }
            return false;
         });
      }
   }

   @FunctionalInterface
   public interface CharTyped {
      boolean onCharTyped(CharacterEvent event);

      static EventStream<CharTyped> newStream() {
         return new EventStream<>((subscribers) -> (input) -> {
            for (CharTyped subscriber : subscribers) {
               if (subscriber != null && subscriber.onCharTyped(input)) {
                  return true;
               }
            }
            return false;
         });
      }
   }

   @FunctionalInterface
   public interface FocusGained {
      void onFocusGained(UIComponent.FocusSource source);

      static EventStream<FocusGained> newStream() {
         return new EventStream<>((subscribers) -> (source) -> {
            for (FocusGained subscriber : subscribers) {
               if (subscriber != null) {
                  subscriber.onFocusGained(source);
               }
            }
         });
      }
   }

   @FunctionalInterface
   public interface FocusLost {
      void onFocusLost();

      static EventStream<FocusLost> newStream() {
         return new EventStream<>((subscribers) -> () -> {
            for (FocusLost subscriber : subscribers) {
               if (subscriber != null) {
                  subscriber.onFocusLost();
               }
            }
         });
      }
   }

   @FunctionalInterface
   public interface MouseEnter {
      void onMouseEnter();

      static EventStream<MouseEnter> newStream() {
         return new EventStream<>((subscribers) -> () -> {
            for (MouseEnter subscriber : subscribers) {
               if (subscriber != null) {
                  subscriber.onMouseEnter();
               }
            }
         });
      }
   }

   @FunctionalInterface
   public interface MouseLeave {
      void onMouseLeave();

      static EventStream<MouseLeave> newStream() {
         return new EventStream<>((subscribers) -> () -> {
            for (MouseLeave subscriber : subscribers) {
               if (subscriber != null) {
                  subscriber.onMouseLeave();
               }
            }
         });
      }
   }
}
