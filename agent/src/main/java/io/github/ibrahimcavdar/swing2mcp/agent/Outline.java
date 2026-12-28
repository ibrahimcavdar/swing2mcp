package io.github.ibrahimcavdar.swing2mcp.agent;

import java.util.ArrayList;
import java.util.List;

/**
 * A snapshot as it is written: one indented line per thing on screen, and, when asked for, which object
 * each line describes, so that a locator can find it. Every toolkit writes its snapshot through this.
 *
 * <p>Where a component shows content of another toolkit (Swing inside JavaFX or the reverse), the toolkit
 * leaves a {@link Slot}; the core has the other toolkit write that content and puts it there.
 */
public final class Outline {

    private final StringBuilder out = new StringBuilder();
    private final List<Entry> entries = new ArrayList<Entry>();
    private final List<Slot> slots = new ArrayList<Slot>();

    /** An object with its own line in the snapshot: what a locator can find. */
    public static final class Entry {
        public final Object element;
        public final String line;
        /** The Java field of the application that holds the object, or null. */
        public final String field;
        /** The entry this one is listed under (its window, group, panel...), or null for a window. */
        public final Entry parent;
        private final Outline outline;
        private final int depth;
        private int start;

        private Entry(Outline outline, Object element, int depth, String line, String field, Entry parent, int start) {
            this.outline = outline;
            this.element = element;
            this.depth = depth;
            this.line = line;
            this.field = field;
            this.parent = parent;
            this.start = start;
        }

        /** The lines of this entry and of everything listed under it, without the entry's own indentation. */
        public String text() {
            return outline.textOf(this);
        }
    }

    /** A place in the text where content of another toolkit belongs. */
    static final class Slot {
        final Object content;
        private final int depth;
        private final int at;
        private final Entry parent;

        private Slot(Object content, int depth, int at, Entry parent) {
            this.content = content;
            this.depth = depth;
            this.at = at;
            this.parent = parent;
        }
    }

    /** The text written so far; a toolkit may cut lines off again. */
    public StringBuilder text() {
        return out;
    }

    public List<Entry> entries() {
        return entries;
    }

    /** Records that the line about to be written with {@link #line} describes element. */
    public void entry(Object element, int depth, String line, String field) {
        entries.add(new Entry(this, element, depth, line, field, above(depth), out.length()));
    }

    /**
     * Content of another toolkit belongs here, listed at depth: call this after the line of the component
     * that shows it. content is an object the other toolkit {@link Toolkit#owns owns}.
     */
    public void slot(Object content, int depth) {
        slots.add(new Slot(content, depth, out.length(), above(depth)));
    }

    List<Slot> slots() {
        return slots;
    }

    /** Puts content into a slot of this outline. With several slots, the last one has to be filled first. */
    void fill(Slot slot, Outline content) {
        StringBuilder indented = new StringBuilder();
        int[] moved = new int[content.entries.size()];
        int next = 0;
        int read = 0;
        for (String line : content.out.toString().split("\n")) {
            while (next < moved.length && content.entries.get(next).start <= read) {
                moved[next++] = slot.at + indented.length();
            }
            read += line.length() + 1;
            if (line.length() > 0) {
                for (int i = 0; i < slot.depth; i++) {
                    indented.append("  ");
                }
                indented.append(line).append('\n');
            }
        }
        out.insert(slot.at, indented);
        int at = 0;
        while (at < entries.size() && entries.get(at).start < slot.at) {
            at++;
        }
        for (int i = at; i < entries.size(); i++) {
            entries.get(i).start += indented.length();
        }
        List<Entry> added = new ArrayList<Entry>();
        for (int i = 0; i < moved.length; i++) {
            Entry from = content.entries.get(i);
            Entry parent = from.parent == null ? slot.parent : added.get(content.entries.indexOf(from.parent));
            added.add(new Entry(this, from.element, from.depth + slot.depth, from.line, from.field, parent, moved[i]));
        }
        entries.addAll(at, added);
    }

    private Entry above(int depth) {
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (entries.get(i).depth < depth) {
                return entries.get(i);
            }
        }
        return null;
    }

    public void line(int depth, String text) {
        for (int i = 0; i < depth; i++) {
            out.append("  ");
        }
        out.append("- ").append(text).append('\n');
    }

    private String textOf(Entry entry) {
        int end = out.length();
        for (int i = entries.indexOf(entry) + 1; i < entries.size(); i++) {
            if (entries.get(i).depth <= entry.depth) {
                end = entries.get(i).start;
                break;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String line : out.substring(entry.start, end).split("\n")) {
            sb.append(line.length() >= entry.depth * 2 ? line.substring(entry.depth * 2) : line).append('\n');
        }
        return sb.toString();
    }
}
