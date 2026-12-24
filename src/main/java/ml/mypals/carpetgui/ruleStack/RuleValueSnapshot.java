package ml.mypals.carpetgui.ruleStack;

import com.google.gson.JsonObject;
import java.util.Locale;
import java.util.Objects;

public record RuleValueSnapshot(String value, boolean isDefault) {
   public JsonObject toJson() {
      JsonObject o = new JsonObject();
      o.addProperty("value", this.value);
      o.addProperty("isDefault", this.isDefault);
      return o;
   }

   public static RuleValueSnapshot fromJson(JsonObject o) {
      // Preserve case: string rule values are case-sensitive. Boolean/enum
      // values are canonicalised when the snapshot is taken (SettingsWatcher),
      // so they must not be force-lowercased here either.
      String v = o.has("value") && !o.get("value").isJsonNull() ? o.get("value").getAsString() : "";
      boolean def = o.has("isDefault") && o.get("isDefault").getAsBoolean();
      return new RuleValueSnapshot(v, def);
   }

   private static boolean isBooleanLiteral(String v) {
      return "true".equalsIgnoreCase(v) || "false".equalsIgnoreCase(v);
   }

   public boolean equals(Object obj) {
      if (!(obj instanceof RuleValueSnapshot snapshot)) {
         return false;
      } else if (this.isDefault != snapshot.isDefault) {
         return false;
      } else if (Objects.equals(this.value, snapshot.value)) {
         return true;
      } else {
         // Only boolean literals compare case-insensitively; string (and any
         // other) values keep their case. Enum values are canonicalised to
         // lower case at snapshot time, so exact comparison is correct there.
         return this.value != null && snapshot.value != null
               && isBooleanLiteral(this.value) && isBooleanLiteral(snapshot.value)
               && this.value.equalsIgnoreCase(snapshot.value);
      }
   }

   public int hashCode() {
      String v = this.value != null && isBooleanLiteral(this.value)
            ? this.value.toLowerCase(Locale.ROOT) : this.value;
      return Objects.hash(v, this.isDefault);
   }
}
