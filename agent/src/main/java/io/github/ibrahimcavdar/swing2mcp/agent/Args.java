package io.github.ibrahimcavdar.swing2mcp.agent;

import java.util.List;
import java.util.Map;

/** Reading request parameters and matching what the caller named. */
public final class Args {

    private Args() {
    }

    public static int pick(List<String> items, String value, Integer index) {
        if (index != null) {
            checkIndex(index, items.size(), "index");
            return index;
        }
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).equals(value)) {
                return i;
            }
        }
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).trim().equalsIgnoreCase(value.trim())) {
                return i;
            }
        }
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).toLowerCase().contains(value.trim().toLowerCase())) {
                return i;
            }
        }
        throw new IllegalArgumentException("No option matching " + Text.quote(value) + "; options: " + items);
    }

    public static void checkIndex(int i, int size, String what) {
        if (i < 0 || i >= size) {
            throw new IllegalArgumentException(what + " " + i + " out of range (0.." + (size - 1) + ")");
        }
    }

    public static int intParam(Map<String, String> p, String key, int def) {
        Integer v = optInt(p, key);
        return v == null ? def : v;
    }

    public static Integer optInt(Map<String, String> p, String key) {
        String v = p.get(key);
        if (Text.isBlank(v)) {
            return null;
        }
        try {
            return Integer.valueOf(v.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Parameter " + key + " must be a number: " + v);
        }
    }
}
