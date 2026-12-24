package ml.mypals.carpetgui.translate;

/**
 * Tiny indirection so AutoTranslator (translate package, common code) can reuse the
 * sentence-trimming logic that lives in the client screen package without creating a
 * hard compile-time dependency direction issue in stonecutter sources.
 */
public final class ScreenUtilsBridge {
    private ScreenUtilsBridge() {
    }

    public static String firstSentence(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        int nl = text.indexOf('\n');
        String line = nl >= 0 ? text.substring(0, nl) : text;
        if (line.length() <= 60) {
            return line;
        }
        int cut = -1;
        for (int i = 0; i < line.length() && i < 60; i++) {
            char c = line.charAt(i);
            if (c == '。' || c == '；' || c == ';' || c == '.' && (i + 1 >= line.length() || line.charAt(i + 1) == ' ')) {
                cut = i + 1;
                break;
            }
        }
        if (cut <= 0) {
            cut = Math.min(60, line.length());
            int space = line.lastIndexOf(' ', cut);
            if (space > 20) {
                cut = space;
            }
        }
        return line.substring(0, cut) + "…";
    }
}
