package io.github.ibrahimcavdar.swing2mcp.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Menu paths such as "File > Open". */
public final class MenuPaths {

    private MenuPaths() {
    }

    public static String[] parts(String path) {
        String[] raw = path.contains(">") ? path.split(">") : path.split("/");
        List<String> parts = new ArrayList<String>();
        for (String part : raw) {
            if (part.trim().length() > 0) {
                parts.add(part.trim());
            }
        }
        if (parts.isEmpty()) {
            throw new IllegalArgumentException("Missing parameter: path (e.g. \"File > Open\")");
        }
        return parts.toArray(new String[0]);
    }

    /** Which of the items at a menu level name means: exactly, then ignoring case and trailing dots. */
    public static int find(List<String> items, String name, String path) {
        int exact = items.indexOf(name);
        if (exact >= 0) {
            return exact;
        }
        for (int i = 0; i < items.size(); i++) {
            if (loose(items.get(i)).equals(loose(name))) {
                return i;
            }
        }
        throw new IllegalArgumentException("No menu item " + Text.quote(name) + " in " + Text.quote(path)
                + "; items there: " + items);
    }

    public static String loose(String s) {
        String t = s.trim().toLowerCase(Locale.ROOT);
        while (t.endsWith(".") || t.endsWith("…")) {
            t = t.substring(0, t.length() - 1).trim();
        }
        return t;
    }

    public static String join(String[] parts) {
        return join(parts, parts.length);
    }

    public static String join(String[] parts, int count) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            sb.append(i > 0 ? " > " : "").append(parts[i]);
        }
        return sb.toString();
    }
}
