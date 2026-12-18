package io.github.wicrobotics.jitbrain.yaml;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One value in a script: a single value (scalar), a list, a mapping or nothing (null).
 * Every node remembers the line it came from, so mistakes can be reported with a line number.
 * This is the only view of YAML the rest of JIT Brain sees; the parser library stays hidden behind it.
 */
public final class YNode {
    public enum Kind { SCALAR, LIST, MAP, NULL }

    public final Kind kind;
    /** 1-based line number in the file. */
    public final int line;
    /** The text of a scalar, otherwise null. */
    public final String text;
    /** True when a scalar was written without quotes. Only unquoted scalars can be numbers or true/false. */
    public final boolean plain;

    private final List<YNode> items;
    private final Map<String, YNode> entries;
    private final Map<String, Integer> keyLines;

    private YNode(Kind kind, int line, String text, boolean plain,
                  List<YNode> items, Map<String, YNode> entries, Map<String, Integer> keyLines) {
        this.kind = kind;
        this.line = line;
        this.text = text;
        this.plain = plain;
        this.items = items;
        this.entries = entries;
        this.keyLines = keyLines;
    }

    public static YNode scalar(int line, String text, boolean plain) {
        return new YNode(Kind.SCALAR, line, text, plain, null, null, null);
    }

    public static YNode nothing(int line) {
        return new YNode(Kind.NULL, line, null, true, null, null, null);
    }

    public static YNode list(int line, List<YNode> items) {
        return new YNode(Kind.LIST, line, null, false, new ArrayList<>(items), null, null);
    }

    public static YNode map(int line, Map<String, YNode> entries, Map<String, Integer> keyLines) {
        return new YNode(Kind.MAP, line, null, false, null,
                new LinkedHashMap<>(entries), new LinkedHashMap<>(keyLines));
    }

    public boolean isScalar() { return kind == Kind.SCALAR; }
    public boolean isList() { return kind == Kind.LIST; }
    public boolean isMap() { return kind == Kind.MAP; }
    public boolean isNull() { return kind == Kind.NULL; }

    /** The items of a list (empty for anything else). */
    public List<YNode> items() {
        return items == null ? Collections.<YNode>emptyList() : Collections.unmodifiableList(items);
    }

    /** The entries of a mapping in file order (empty for anything else). */
    public Map<String, YNode> entries() {
        return entries == null ? Collections.<String, YNode>emptyMap() : Collections.unmodifiableMap(entries);
    }

    /** The value stored under a key, or null when this is not a mapping or has no such key. */
    public YNode get(String key) {
        return entries == null ? null : entries.get(key);
    }

    public boolean has(String key) {
        return entries != null && entries.containsKey(key);
    }

    /** The line a key was written on (falls back to this node's line). */
    public int keyLine(String key) {
        Integer l = keyLines == null ? null : keyLines.get(key);
        return l == null ? line : l;
    }

    /** True for an unquoted scalar that reads as a number, such as 12, -3.5 or 1e3. */
    public boolean isNumber() {
        return kind == Kind.SCALAR && plain && NUMBER.matcher(text).matches();
    }

    public double number() {
        return Double.parseDouble(text);
    }

    /** True for an unquoted {@code true} or {@code false}. Nothing else counts (not yes, no, on or off). */
    public boolean isBoolean() {
        return kind == Kind.SCALAR && plain && (text.equals("true") || text.equals("false"));
    }

    public boolean bool() {
        return text.equals("true");
    }

    /** A short description for error messages. */
    public String describe() {
        switch (kind) {
            case SCALAR: return "\"" + text + "\"";
            case LIST: return "a list";
            case MAP: return "a mapping";
            default: return "nothing";
        }
    }

    private static final java.util.regex.Pattern NUMBER =
            java.util.regex.Pattern.compile("[-+]?(\\d+\\.?\\d*|\\.\\d+)([eE][-+]?\\d+)?");
}
