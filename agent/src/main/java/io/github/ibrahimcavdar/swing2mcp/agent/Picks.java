package io.github.ibrahimcavdar.swing2mcp.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static io.github.ibrahimcavdar.swing2mcp.agent.Args.optInt;

/** What to select, when a request names several entries. */
public final class Picks {

    private Picks() {
    }

    /** An entry of a multi-selection: a row/index or a value, optionally a range up to toRow/toValue. */
    public static final class Pick {
        public final Integer row;
        public final String value;
        public final Integer toRow;
        public final String toValue;

        Pick(Integer row, String value, Integer toRow, String toValue) {
            this.row = row;
            this.value = value;
            this.toRow = toRow;
            this.toValue = toValue;
        }

        public boolean range() {
            return toRow != null || toValue != null;
        }

        public String label() {
            String from = value != null ? Text.quote(value, 60) : "#" + row;
            return range() ? from + " to " + (toValue != null ? Text.quote(toValue, 60) : "#" + toRow) : from;
        }
    }

    public static List<Pick> parse(Map<String, String> p) {
        List<Pick> picks = new ArrayList<Pick>();
        String values = p.get("values");
        if (!Text.isBlank(values)) {
            for (String line : values.split("\n")) {
                String v = line.replace("\r", "");
                if (!Text.isBlank(v)) {
                    picks.add(new Pick(null, v, null, null));
                }
            }
        }
        String indexes = p.get("indexes");
        if (!Text.isBlank(indexes)) {
            for (String part : indexes.trim().split("[,;\\s]+")) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*(?:-|\\.\\.)\\s*(\\d+)").matcher(part);
                try {
                    if (m.matches()) {
                        picks.add(new Pick(Integer.valueOf(m.group(1)), null, Integer.valueOf(m.group(2)), null));
                    } else if (part.length() > 0) {
                        picks.add(new Pick(Integer.valueOf(part), null, null, null));
                    }
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("indexes must be numbers or ranges such as \"0,2,5-8\": " + indexes);
                }
            }
        }
        String value = Text.isBlank(p.get("value")) ? null : p.get("value");
        Integer index = optInt(p, "index");
        String to = Text.isBlank(p.get("to")) ? null : p.get("to");
        if (value != null || index != null) {
            Integer toRow = null;
            if (to != null && value == null) {
                try {
                    toRow = Integer.valueOf(to.trim());
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("With index, to must be an index too: " + to);
                }
            }
            picks.add(new Pick(index, value, toRow, value != null ? to : null));
        } else if (to != null) {
            throw new IllegalArgumentException("to ends a range: give its start as value or index");
        }
        if (picks.isEmpty()) {
            throw new IllegalArgumentException("Say what to select: value, index, values or indexes");
        }
        return picks;
    }
}
