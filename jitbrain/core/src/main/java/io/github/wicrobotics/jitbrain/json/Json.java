package io.github.wicrobotics.jitbrain.json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A small JSON reader, enough for Pedro Pathing Visualizer exports.
 * Objects become {@code Map<String, Object>}, arrays become {@code List<Object>}, numbers become
 * {@code Double}; strings, booleans and null map to their Java equivalents.
 */
public final class Json {
    private final String s;
    private int i;

    private Json(String s) {
        this.s = s;
    }

    /** @throws IllegalArgumentException with the line number when the text is not valid JSON */
    public static Object parse(String text) {
        Json p = new Json(text.startsWith("\uFEFF") ? text.substring(1) : text);
        p.ws();
        Object value = p.value();
        p.ws();
        if (p.i < p.s.length()) throw p.fail("unexpected text after the end of the JSON value");
        return value;
    }

    private Object value() {
        if (i >= s.length()) throw fail("unexpected end of file");
        char c = s.charAt(i);
        switch (c) {
            case '{': return object();
            case '[': return array();
            case '"': return string();
            case 't': expect("true"); return Boolean.TRUE;
            case 'f': expect("false"); return Boolean.FALSE;
            case 'n': expect("null"); return null;
            default: return number();
        }
    }

    private Map<String, Object> object() {
        Map<String, Object> map = new LinkedHashMap<>();
        i++;
        ws();
        if (peek() == '}') { i++; return map; }
        while (true) {
            ws();
            if (peek() != '"') throw fail("expected a quoted key");
            String key = string();
            ws();
            if (peek() != ':') throw fail("expected ':' after the key \"" + key + "\"");
            i++;
            ws();
            map.put(key, value());
            ws();
            char c = peek();
            i++;
            if (c == '}') return map;
            if (c != ',') throw fail("expected ',' or '}'");
        }
    }

    private List<Object> array() {
        List<Object> list = new ArrayList<>();
        i++;
        ws();
        if (peek() == ']') { i++; return list; }
        while (true) {
            ws();
            list.add(value());
            ws();
            char c = peek();
            i++;
            if (c == ']') return list;
            if (c != ',') throw fail("expected ',' or ']'");
        }
    }

    private String string() {
        StringBuilder sb = new StringBuilder();
        i++;
        while (true) {
            if (i >= s.length()) throw fail("text is missing its closing quote");
            char c = s.charAt(i++);
            if (c == '"') return sb.toString();
            if (c != '\\') { sb.append(c); continue; }
            if (i >= s.length()) throw fail("text is missing its closing quote");
            char e = s.charAt(i++);
            switch (e) {
                case 'n': sb.append('\n'); break;
                case 't': sb.append('\t'); break;
                case 'r': sb.append('\r'); break;
                case 'b': sb.append('\b'); break;
                case 'f': sb.append('\f'); break;
                case 'u':
                    if (i + 4 > s.length()) throw fail("incomplete \\u escape");
                    try {
                        sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                    } catch (NumberFormatException ex) {
                        throw fail("bad \\u escape");
                    }
                    i += 4;
                    break;
                default: sb.append(e);
            }
        }
    }

    private Double number() {
        int start = i;
        while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
        if (start == i) throw fail("unexpected character '" + s.charAt(i) + "'");
        try {
            return Double.valueOf(s.substring(start, i));
        } catch (NumberFormatException e) {
            throw fail("\"" + s.substring(start, i) + "\" is not a number");
        }
    }

    private void expect(String word) {
        if (!s.startsWith(word, i)) throw fail("unexpected text");
        i += word.length();
    }

    private char peek() {
        if (i >= s.length()) throw fail("unexpected end of file");
        return s.charAt(i);
    }

    private void ws() {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
    }

    private IllegalArgumentException fail(String message) {
        int line = 1;
        for (int k = 0; k < i && k < s.length(); k++) if (s.charAt(k) == '\n') line++;
        return new IllegalArgumentException("line " + line + ": " + message);
    }
}
