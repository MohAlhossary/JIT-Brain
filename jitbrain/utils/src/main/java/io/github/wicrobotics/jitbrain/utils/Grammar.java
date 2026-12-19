package io.github.wicrobotics.jitbrain.utils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A grammar as {@link GrammarParser} reads it from GRAMMAR.md: named rules, each an expression over
 * YAML maps, YAML lists, XML elements, fixed words and regular expressions.
 */
public final class Grammar {
    /** Names that need no rule: any number, any text, true or false, and an empty value. */
    public static final List<String> BUILT_IN = Collections.unmodifiableList(
            Arrays.asList("number", "text", "bool", "nothing"));

    /** The rules, in the order they are written. */
    public final Map<String, Rule> rules = new LinkedHashMap<>();

    public Rule rule(String name) {
        return rules.get(name);
    }

    /** {@code name = expression ;} with the comment written just above it. */
    public static final class Rule {
        public final String name;
        public final Expr expr;
        public final String comment;
        public final int line;

        public Rule(String name, Expr expr, String comment, int line) {
            this.name = name;
            this.expr = expr;
            this.comment = comment;
            this.line = line;
        }
    }

    /** One part of a rule. */
    public abstract static class Expr {
        public final int line;

        Expr(int line) {
            this.line = line;
        }
    }

    /** {@code a | b | c}, also written in parentheses. */
    public static final class Choice extends Expr {
        public final List<Expr> options;

        public Choice(int line, List<Expr> options) {
            super(line);
            this.options = options;
        }
    }

    /** A fixed value: a word ({@code "tangent"}), a number ({@code 1}) or a truth value ({@code true}). */
    public static final class Literal extends Expr {
        /** A String, a Double or a Boolean. */
        public final Object value;

        public Literal(int line, Object value) {
            super(line);
            this.value = value;
        }

        public boolean isWord() {
            return value instanceof String;
        }
    }

    /** {@code /regex/}: a word matching a Java regular expression. */
    public static final class Pattern extends Expr {
        public final String regex;

        public Pattern(int line, String regex) {
            super(line);
            this.regex = regex;
        }
    }

    /** The name of another rule, or of a built-in such as {@code number}. */
    public static final class Ref extends Expr {
        public final String name;

        public Ref(int line, String name) {
            super(line);
            this.name = name;
        }
    }

    /** {@code { "key": a, "key"?: b = 3, rule*: c, ...other }}: a YAML map. */
    public static final class MapExpr extends Expr {
        public final List<Entry> entries = new ArrayList<>();
        /** Rules whose keys are brought in with {@code ...rule}. */
        public final List<Ref> spreads = new ArrayList<>();

        public MapExpr(int line) {
            super(line);
        }
    }

    /** One entry of a map, or one attribute of an element. */
    public static final class Entry {
        /** The fixed key, or null when {@link #keyRule} gives the key's shape. */
        public final String key;
        /** For {@code rule: value} and {@code rule*: value}: the rule a key must match. */
        public final Ref keyRule;
        public final boolean optional;
        /** {@code rule*:}, any number of such entries. */
        public final boolean repeated;
        public final Expr value;
        /** The value used when an optional key is left out, or null. */
        public final Literal fallback;
        public final int line;

        public Entry(int line, String key, Ref keyRule, boolean optional, boolean repeated, Expr value, Literal fallback) {
            this.line = line;
            this.key = key;
            this.keyRule = keyRule;
            this.optional = optional;
            this.repeated = repeated;
            this.value = value;
            this.fallback = fallback;
        }
    }

    /** {@code [ a* ]}, {@code [ a+ ]} or {@code [ a, b ]}: a YAML list. */
    public static final class ListExpr extends Expr {
        /** For {@code [ a* ]} and {@code [ a+ ]}: the item; otherwise null. */
        public final Expr item;
        /** 0 or 1, for {@code *} or {@code +}. */
        public final int min;
        /** For {@code [ a, b ]}: exactly these items; otherwise empty. */
        public final List<Expr> fixed;

        public ListExpr(int line, Expr item, int min, List<Expr> fixed) {
            super(line);
            this.item = item;
            this.min = min;
            this.fixed = fixed;
        }
    }

    /** {@code <tag attr: a, attr?: b/>} or {@code <tag attr: a> child*}: an XML element. */
    public static final class Element extends Expr {
        public final String tag;
        public final List<Entry> attributes = new ArrayList<>();
        /** What may appear inside, or null for an element that holds nothing. */
        public final Expr children;
        /** For children: 0 or 1 for {@code *} or {@code +}, or -1 for exactly one. */
        public final int min;

        public Element(int line, String tag, Expr children, int min) {
            super(line);
            this.tag = tag;
            this.children = children;
            this.min = min;
        }
    }
}
