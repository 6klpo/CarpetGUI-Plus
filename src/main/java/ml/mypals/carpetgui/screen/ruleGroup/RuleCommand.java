package ml.mypals.carpetgui.screen.ruleGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import ml.mypals.carpetgui.CarpetGUIClient;

/**
 * One line of a rule group file.
 *
 * <p>Understandable lines are rule assignments for a known manager
 * ({@code /carpet <rule> <value>}, {@code /carpet setDefault <rule> <value>},
 * {@code /carpet removeDefault <rule>}, {@code /gamerule <rule> <value>}).
 * Everything else is kept verbatim as a custom command; those are only run
 * after an explicit confirmation (see RuleGroupScreen), because an imported
 * group file must not silently execute arbitrary commands.
 */
public record RuleCommand(int id, String prefix, String ruleName, String value, boolean locked,
                          boolean removeDefault, boolean understandable) {

   /** Backwards-compatible constructor used by the screens that build commands. */
   public RuleCommand(int id, String prefix, String ruleName, String value, boolean locked, boolean understandable) {
      this(id, prefix, ruleName, value, locked, false, understandable);
   }

   // A token is either a double-quoted string (with backslash escapes) or a run of non-space chars.
   private static final Pattern TOKEN = Pattern.compile("\"((?:\\\\.|[^\"\\\\])*)\"|(\\S+)");

   public String toCommand(String overrideValue) {
      // A non-null override (e.g. the current textbox content) wins even when empty:
      // clearing the box must not resurrect the stored value on execute/save.
      String finalValue = overrideValue != null ? overrideValue.trim()
            : (this.value != null ? this.value.trim() : "");
      if (!this.understandable || this.prefix == null || this.ruleName == null) {
         return finalValue;
      }
      StringBuilder sb = new StringBuilder("/").append(this.prefix);
      if (!"gamerule".equals(this.prefix)) {
         if (this.removeDefault) {
            sb.append(" removeDefault");
         } else if (this.locked) {
            sb.append(" setDefault");
         }
      }
      sb.append(' ').append(this.ruleName);
      // removeDefault takes no value; a missing value stays missing (query form)
      // instead of producing a trailing space / empty argument.
      if (!this.removeDefault && !finalValue.isEmpty()) {
         sb.append(' ').append(quoteValue(finalValue));
      }
      return sb.toString();
   }

   /**
    * Quotes a rule value when it would otherwise be split or misread by Brigadier:
    * values containing whitespace, quotes or backslashes are wrapped in double
    * quotes with escapes. Already-quoted and plain values pass through unchanged,
    * so enum/number/boolean values keep their exact original form.
    */
   public static String quoteValue(String value) {
      if (value == null || value.isEmpty()) {
         return value == null ? "" : value;
      }
      if (isQuoted(value)) {
         return value;
      }
      boolean needsQuoting = false;
      for (int i = 0; i < value.length(); i++) {
         char c = value.charAt(i);
         if (Character.isWhitespace(c) || c == '"' || c == '\\') {
            needsQuoting = true;
            break;
         }
      }
      if (!needsQuoting) {
         return value;
      }
      return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
   }

   private static boolean isQuoted(String value) {
      return value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")
            && TOKEN.matcher(value).matches();
   }

   /** Strips one layer of double quotes and resolves backslash escapes. */
   public static String unquoteValue(String value) {
      if (value == null) {
         return null;
      }
      String trimmed = value.trim();
      if (!isQuoted(trimmed)) {
         return trimmed;
      }
      String inner = trimmed.substring(1, trimmed.length() - 1);
      StringBuilder sb = new StringBuilder(inner.length());
      for (int i = 0; i < inner.length(); i++) {
         char c = inner.charAt(i);
         if (c == '\\' && i + 1 < inner.length()) {
            sb.append(inner.charAt(++i));
         } else {
            sb.append(c);
         }
      }
      return sb.toString();
   }

   /** Builds a manager rule command (no leading slash) with the value safely quoted. */
   public static String buildRuleCommand(String manager, String action, String ruleName, String value) {
      StringBuilder sb = new StringBuilder();
      sb.append(manager == null || manager.isEmpty() ? "carpet" : manager);
      if (action != null && !action.isEmpty()) {
         sb.append(' ').append(action);
      }
      sb.append(' ').append(ruleName);
      if (value != null && !value.trim().isEmpty()) {
         sb.append(' ').append(quoteValue(value.trim()));
      }
      return sb.toString();
   }

   public static RuleCommand tryParse(int linecode, String raw) {
      if (raw == null) {
         return null;
      }
      String line = raw.strip();
      if (line.isEmpty() || line.startsWith("#")) {
         return null;
      }
      String body = line.startsWith("/") ? line.substring(1).strip() : line;
      if (body.isEmpty()) {
         return createCustomCommand(linecode, raw);
      }

      // Tokenize with positions so the value can be "the rest of the line"
      // (values may contain spaces, quoted or not) instead of a single word.
      List<String> tokens = new ArrayList<>();
      List<Integer> tokenEnds = new ArrayList<>();
      Matcher matcher = TOKEN.matcher(body);
      while (matcher.find()) {
         tokens.add(matcher.group(1) != null ? unquoteValue(matcher.group(0)) : matcher.group(2));
         tokenEnds.add(matcher.end());
      }
      if (tokens.isEmpty()) {
         return createCustomCommand(linecode, raw);
      }

      String prefix = tokens.get(0).toLowerCase(Locale.ROOT);
      boolean knownManager = CarpetGUIClient.cachedManagers != null
            && CarpetGUIClient.cachedManagers.stream().anyMatch((m) -> m != null && m.equalsIgnoreCase(prefix));
      if (!knownManager && !"gamerule".equals(prefix)) {
         return createCustomCommand(linecode, raw);
      }

      int idx = 1;
      boolean isLocked = false;
      boolean isRemoveDefault = false;
      if (idx < tokens.size() && !"gamerule".equals(prefix)) {
         if (tokens.get(idx).equalsIgnoreCase("setDefault")) {
            isLocked = true;
            idx++;
         } else if (tokens.get(idx).equalsIgnoreCase("removeDefault")) {
            isRemoveDefault = true;
            idx++;
         }
      }
      if (idx >= tokens.size()) {
         // "/carpet", "/carpet setDefault" etc.: no rule name. Keep verbatim
         // as a custom line instead of crashing or inventing a rule.
         return createCustomCommand(linecode, raw);
      }
      String name = tokens.get(idx);
      // Missing value ("/carpet someRule") is a valid query form: value stays
      // empty rather than throwing IndexOutOfBounds like the old split-based parse.
      String rest = body.substring(tokenEnds.get(idx)).strip();
      String value = isRemoveDefault ? "" : unquoteValue(rest);
      return new RuleCommand(linecode, prefix, name, value, isLocked, isRemoveDefault, true);
   }

   private static RuleCommand createCustomCommand(int linecode, String originalLine) {
      return new RuleCommand(linecode, null, null, originalLine.strip(), false, false, false);
   }

   public boolean isCustomCommand() {
      return !this.understandable;
   }

   /** True for lines that are not a plain manager/gamerule assignment and need confirmation before running. */
   public boolean needsExecutionConfirmation() {
      return !this.understandable;
   }
}
