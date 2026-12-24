package ml.mypals.carpetgui.ui.core;

import java.util.Objects;
import java.util.function.Function;

public class Sizing {
   private static final Sizing CONTENT_SIZING = new Sizing(0, Sizing.Method.CONTENT);
   public final Method method;
   public final int value;
   /** Lower pixel bound applied after the base method resolves; 0 = none. */
   public final int minValue;
   /** Upper pixel bound applied after the base method resolves; MAX_VALUE = none. */
   public final int maxValue;

   private Sizing(int value, Method method) {
      this(value, method, 0, Integer.MAX_VALUE);
   }

   private Sizing(int value, Method method, int minValue, int maxValue) {
      this.method = method;
      this.value = value;
      this.minValue = Math.max(0, minValue);
      this.maxValue = Math.max(this.minValue, maxValue);
   }

   public int inflate(int space, Function<Sizing, Integer> contentSizeFunction) {
      int inflated = switch (this.method) {
         case FIXED -> this.value;
         case CONTENT -> (Integer)contentSizeFunction.apply(this) + this.value * 2;
         case FILL -> Math.round((float)this.value / 100.0F * (float)Math.max(0, space));
      };
      int lo = this.minValue;
      int hi = this.maxValue;
      if (this.method == Method.FILL && this.value <= 100) {
         // A fill sizing is a share of the available space: its minimum must
         // yield when the container itself is narrower than that minimum,
         // otherwise narrow windows overflow instead of shrinking.
         hi = Math.min(hi, Math.max(0, space));
         lo = Math.min(lo, hi);
      }
      return Math.max(0, Math.max(lo, Math.min(hi, inflated)));
   }

   public static Sizing fixed(int value) {
      return new Sizing(value, Sizing.Method.FIXED);
   }

   /** Fixed pixel size clamped into [min, max]. */
   public static Sizing fixedClamped(int value, int min, int max) {
      return new Sizing(value, Sizing.Method.FIXED, min, max);
   }

   public static Sizing content() {
      return CONTENT_SIZING;
   }

   public static Sizing content(int padding) {
      return new Sizing(padding, Sizing.Method.CONTENT);
   }

   /** Content size (no padding) clamped into [min, max] pixels. */
   public static Sizing contentClamped(int min, int max) {
      return new Sizing(0, Sizing.Method.CONTENT, min, max);
   }

   /** Content size with padding, clamped into [min, max] pixels. */
   public static Sizing contentClamped(int padding, int min, int max) {
      return new Sizing(padding, Sizing.Method.CONTENT, min, max);
   }

   public static Sizing fill() {
      return fill(100);
   }

   public static Sizing fill(int percent) {
      return new Sizing(percent, Sizing.Method.FILL);
   }

   /**
    * Percent of the available space, clamped into [min, max] pixels. The
    * minimum yields to the available space (see {@link #inflate}), so
    * {@code fillClamped(100, 300, 980)} in a 320px container resolves to
    * 320, not to an overflowing minimum.
    */
   public static Sizing fillClamped(int percent, int min, int max) {
      return new Sizing(percent, Sizing.Method.FILL, min, max);
   }

   /** Copy of this sizing with pixel bounds [min, max] applied on resolve. */
   public Sizing clamp(int min, int max) {
      return new Sizing(this.value, this.method, min, max);
   }

   /** Copy of this sizing with a lower pixel bound. */
   public Sizing atLeast(int min) {
      return new Sizing(this.value, this.method, min, this.maxValue);
   }

   /** Copy of this sizing with an upper pixel bound. */
   public Sizing atMost(int max) {
      return new Sizing(this.value, this.method, this.minValue, max);
   }

   public boolean isContent() {
      return this.method == Sizing.Method.CONTENT;
   }

   public float contentFactor() {
      return this.isContent() ? 1.0F : 0.0F;
   }

   public boolean equals(Object o) {
      if (this == o) {
         return true;
      } else if (o != null && this.getClass() == o.getClass()) {
         Sizing sizing = (Sizing)o;
         return this.value == sizing.value && this.method == sizing.method
            && this.minValue == sizing.minValue && this.maxValue == sizing.maxValue;
      } else {
         return false;
      }
   }

   public int hashCode() {
      return Objects.hash(this.method, this.value, this.minValue, this.maxValue);
   }

   public String toString() {
      String base = switch (this.method) {
         case FIXED -> "fixed(" + this.value + ")";
         case CONTENT -> "content(" + this.value + ")";
         case FILL -> "fill(" + this.value + ")";
      };
      return this.minValue == 0 && this.maxValue == Integer.MAX_VALUE
         ? base : base + ".clamp(" + this.minValue + ", " + this.maxValue + ")";
   }

   public enum Method {
      FIXED,
      CONTENT,
      FILL
   }
}
