package io.github.wicrobotics.jitbrain.utils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import io.github.wicrobotics.jitbrain.utils.Grammar.Choice;
import io.github.wicrobotics.jitbrain.utils.Grammar.Element;
import io.github.wicrobotics.jitbrain.utils.Grammar.Entry;
import io.github.wicrobotics.jitbrain.utils.Grammar.Expr;
import io.github.wicrobotics.jitbrain.utils.Grammar.ListExpr;
import io.github.wicrobotics.jitbrain.utils.Grammar.Literal;
import io.github.wicrobotics.jitbrain.utils.Grammar.MapExpr;
import io.github.wicrobotics.jitbrain.utils.Grammar.Ref;
import io.github.wicrobotics.jitbrain.utils.Grammar.Rule;

/**
 * Reads the notation GRAMMAR.md describes. In a Markdown file only the {@code ```ebnf} blocks are
 * read; any other file is read whole. Line numbers in errors are those of the file.
 *
 * <pre>
 * grammar = rule*
 * rule    = NAME "=" choice ";"
 * choice  = term ("|" term)*
 * term    = WORD | NUMBER | "true" | "false" | REGEX | NAME | "(" choice ")" | map | list | element
 * map     = "{" [entry ("," entry)*] "}"
 * entry   = "..." NAME | WORD ["?"] ":" choice ["=" literal] | NAME ["*"] ":" choice
 * list    = "[" choice ("*" | "+") "]" | "[" choice ("," choice)* "]"
 * element = "<" NAME [attr ("," attr)*] ("/>" | ">" term ["*" | "+"])
 * attr    = NAME ["?"] ":" choice ["=" literal]
 * </pre>
 */
public final class GrammarParser {
    private final String file;
    private final List<Token> tokens;
    private final List<int[]> commentLines;   // {line} of each comment, with its text in comments
    private final List<String> comments;
    private int pos;

    private GrammarParser(String file, String text) {
        this.file = file;
        this.tokens = new ArrayList<>();
        this.commentLines = new ArrayList<>();
        this.comments = new ArrayList<>();
        tokenize(text);
    }

    /** Parses and checks a grammar; throws {@link GrammarError} listing the first mistake found. */
    public static Grammar parse(String file, String text) {
        String source = file.toLowerCase().endsWith(".md") ? ebnfBlocks(text) : text;
        Grammar grammar = new GrammarParser(file, source).grammar();
        GrammarChecker.check(file, grammar);
        return grammar;
    }

    /** The {@code ```ebnf} blocks of a Markdown file, every other line left empty so line numbers stay. */
    static String ebnfBlocks(String markdown) {
        StringBuilder out = new StringBuilder();
        boolean inside = false;
        for (String line : markdown.split("\r?\n", -1)) {
            String trimmed = line.trim();
            if (!inside && trimmed.equals("```ebnf")) {
                inside = true;
                out.append('\n');
            } else if (inside && trimmed.equals("```")) {
                inside = false;
                out.append('\n');
            } else {
                out.append(inside ? line : "").append('\n');
            }
        }
        return out.toString();
    }

    // ------------------------------------------------------------------ tokens

    private enum Kind { NAME, WORD, NUMBER, REGEX, PUNCT, END }

    private static final class Token {
        final Kind kind;
        final String text;
        final int line;

        Token(Kind kind, String text, int line) {
            this.kind = kind;
            this.text = text;
            this.line = line;
        }

        boolean is(String punct) {
            return kind == Kind.PUNCT && text.equals(punct);
        }

        String describe() {
            switch (kind) {
                case END: return "the end of the grammar";
                case WORD: return "\"" + text + "\"";
                case REGEX: return "/" + text + "/";
                default: return "'" + text + "'";
            }
        }
    }

    private void tokenize(String s) {
        int line = 1;
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\n') {
                line++;
                i++;
            } else if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '#') {
                int end = s.indexOf('\n', i);
                if (end < 0) end = s.length();
                commentLines.add(new int[]{line});
                comments.add(s.substring(i + 1, end).trim());
                i = end;
            } else if (c == '"') {
                StringBuilder word = new StringBuilder();
                int j = i + 1;
                while (j < s.length() && s.charAt(j) != '"') {
                    if (s.charAt(j) == '\n') throw error(line, "a word in quotes must end on the same line.");
                    if (s.charAt(j) == '\\' && j + 1 < s.length()) j++;
                    word.append(s.charAt(j));
                    j++;
                }
                if (j >= s.length()) throw error(line, "a word in quotes is not closed.");
                tokens.add(new Token(Kind.WORD, word.toString(), line));
                i = j + 1;
            } else if (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '>') {
                tokens.add(new Token(Kind.PUNCT, "/>", line));
                i += 2;
            } else if (c == '/') {
                StringBuilder regex = new StringBuilder();
                int j = i + 1;
                while (j < s.length() && s.charAt(j) != '/') {
                    if (s.charAt(j) == '\n') throw error(line, "a regular expression must end on the same line.");
                    if (s.charAt(j) == '\\' && j + 1 < s.length() && s.charAt(j + 1) == '/') j++;   // \/ is a slash
                    else if (s.charAt(j) == '\\' && j + 1 < s.length()) regex.append(s.charAt(j++));
                    regex.append(s.charAt(j));
                    j++;
                }
                if (j >= s.length()) throw error(line, "a regular expression is not closed with /.");
                tokens.add(new Token(Kind.REGEX, regex.toString(), line));
                i = j + 1;
            } else if (s.startsWith("...", i)) {
                tokens.add(new Token(Kind.PUNCT, "...", line));
                i += 3;
            } else if (Character.isDigit(c) || (c == '-' && i + 1 < s.length() && Character.isDigit(s.charAt(i + 1)))) {
                int j = i + 1;
                while (j < s.length() && (Character.isDigit(s.charAt(j)) || s.charAt(j) == '.')) j++;
                tokens.add(new Token(Kind.NUMBER, s.substring(i, j), line));
                i = j;
            } else if (c >= 'a' && c <= 'z') {
                int j = i + 1;
                while (j < s.length() && isNameChar(s.charAt(j))) j++;
                // a name does not end with a dash, so "a-" in "a- b" is not taken for a name
                while (s.charAt(j - 1) == '-') j--;
                tokens.add(new Token(Kind.NAME, s.substring(i, j), line));
                i = j;
            } else if ("=;|{}[]()<>,:?*+".indexOf(c) >= 0) {
                tokens.add(new Token(Kind.PUNCT, String.valueOf(c), line));
                i++;
            } else {
                throw error(line, "unexpected character '" + c + "'.");
            }
        }
        tokens.add(new Token(Kind.END, "", line));
    }

    private static boolean isNameChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-';
    }

    // ------------------------------------------------------------------ rules

    private Grammar grammar() {
        Grammar grammar = new Grammar();
        while (peek().kind != Kind.END) {
            Token name = next();
            if (name.kind != Kind.NAME) throw error(name.line, "a rule must start with its name, not " + name.describe() + ".");
            if (Grammar.BUILT_IN.contains(name.text) || name.text.equals("true") || name.text.equals("false")) {
                throw error(name.line, "\"" + name.text + "\" is built in and cannot be a rule's name.");
            }
            expect("=", "after the rule's name \"" + name.text + "\"");
            Expr expr = choice();
            expect(";", "at the end of the rule \"" + name.text + "\"");
            if (grammar.rules.containsKey(name.text)) {
                throw error(name.line, "the rule \"" + name.text + "\" is defined twice (first on line "
                        + grammar.rules.get(name.text).line + ").");
            }
            grammar.rules.put(name.text, new Rule(name.text, expr, commentAbove(name.line), name.line));
        }
        return grammar;
    }

    /** The comment lines directly above {@code line}, joined; "" when there are none. */
    private String commentAbove(int line) {
        List<String> lines = new ArrayList<>();
        int want = line - 1;
        for (int k = commentLines.size() - 1; k >= 0; k--) {
            int at = commentLines.get(k)[0];
            if (at > want) continue;
            if (at < want) break;
            lines.add(0, comments.get(k));
            want--;
        }
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(l);
        }
        return sb.toString();
    }

    private Expr choice() {
        int line = peek().line;
        List<Expr> options = new ArrayList<>();
        options.add(term());
        while (peek().is("|")) {
            next();
            options.add(term());
        }
        return options.size() == 1 ? options.get(0) : new Choice(line, options);
    }

    private Expr term() {
        Token t = next();
        switch (t.kind) {
            case WORD:
                return new Literal(t.line, t.text);
            case NUMBER:
                return number(t);
            case REGEX:
                return new Grammar.Pattern(t.line, t.text);
            case NAME:
                if (t.text.equals("true") || t.text.equals("false")) return new Literal(t.line, Boolean.valueOf(t.text));
                return new Ref(t.line, t.text);
            default:
                break;
        }
        if (t.is("(")) {
            Expr inside = choice();
            expect(")", "to close the '(' on line " + t.line);
            return inside;
        }
        if (t.is("{")) return map(t.line);
        if (t.is("[")) return list(t.line);
        if (t.is("<")) return element(t.line);
        throw error(t.line, "expected a word, a rule, a map, a list or an element, not " + t.describe() + ".");
    }

    private Literal number(Token t) {
        try {
            return new Literal(t.line, Double.valueOf(t.text));
        } catch (NumberFormatException e) {
            throw error(t.line, "\"" + t.text + "\" is not a number.");
        }
    }

    private Literal literal(String what) {
        Token t = next();
        if (t.kind == Kind.WORD) return new Literal(t.line, t.text);
        if (t.kind == Kind.NUMBER) return number(t);
        if (t.kind == Kind.NAME && (t.text.equals("true") || t.text.equals("false"))) {
            return new Literal(t.line, Boolean.valueOf(t.text));
        }
        throw error(t.line, what + " must be a word in quotes, a number, true or false, not " + t.describe() + ".");
    }

    private MapExpr map(int line) {
        MapExpr map = new MapExpr(line);
        if (peek().is("}")) {
            next();
            return map;
        }
        while (true) {
            Token t = next();
            if (t.is("...")) {
                Token name = next();
                if (name.kind != Kind.NAME) throw error(name.line, "'...' must be followed by the name of a map rule.");
                map.spreads.add(new Ref(name.line, name.text));
            } else if (t.kind == Kind.WORD) {
                boolean optional = accept("?");
                expect(":", "after the key \"" + t.text + "\"");
                Expr value = choice();
                Literal fallback = null;
                if (accept("=")) {
                    if (!optional) throw error(t.line, "only an optional key (\"" + t.text + "\"?) can have a default.");
                    fallback = literal("the default of \"" + t.text + "\"");
                }
                map.entries.add(new Entry(t.line, t.text, null, optional, false, value, fallback));
            } else if (t.kind == Kind.NAME) {
                boolean repeated = accept("*");
                expect(":", "after the key rule " + t.text);
                Expr value = choice();
                map.entries.add(new Entry(t.line, null, new Ref(t.line, t.text), repeated, repeated, value, null));
            } else {
                throw error(t.line, "expected a key in quotes, a rule name or '...', not " + t.describe() + ".");
            }
            if (accept(",")) continue;
            expect("}", "to close the '{' on line " + line);
            return map;
        }
    }

    private ListExpr list(int line) {
        Expr first = choice();
        if (accept("*")) {
            expect("]", "to close the '[' on line " + line);
            return new ListExpr(line, first, 0, new ArrayList<Expr>());
        }
        if (accept("+")) {
            expect("]", "to close the '[' on line " + line);
            return new ListExpr(line, first, 1, new ArrayList<Expr>());
        }
        List<Expr> fixed = new ArrayList<>();
        fixed.add(first);
        while (accept(",")) fixed.add(choice());
        expect("]", "to close the '[' on line " + line);
        return new ListExpr(line, null, fixed.size(), fixed);
    }

    private Element element(int line) {
        Token tag = next();
        if (tag.kind != Kind.NAME) throw error(tag.line, "'<' must be followed by the element's tag.");
        List<Entry> attributes = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        if (!peek().is("/>") && !peek().is(">")) {
            do {
                Token name = next();
                if (name.kind != Kind.NAME) {
                    throw error(name.line, "expected an attribute name in <" + tag.text + ">, not " + name.describe() + ".");
                }
                if (!seen.add(name.text)) throw error(name.line, "<" + tag.text + "> has the attribute " + name.text + " twice.");
                boolean optional = accept("?");
                expect(":", "after the attribute " + name.text);
                Expr value = choice();
                Literal fallback = null;
                if (accept("=")) {
                    if (!optional) throw error(name.line, "only an optional attribute (" + name.text + "?) can have a default.");
                    fallback = literal("the default of " + name.text);
                }
                attributes.add(new Entry(name.line, name.text, null, optional, false, value, fallback));
            } while (accept(","));
        }
        Element element;
        if (accept("/>")) {
            element = new Element(line, tag.text, null, 0);
        } else {
            expect(">", "or '/>' to end <" + tag.text);
            Expr children = term();
            int min = accept("*") ? 0 : accept("+") ? 1 : -1;
            element = new Element(line, tag.text, children, min);
        }
        element.attributes.addAll(attributes);
        return element;
    }

    // ------------------------------------------------------------------ helpers

    private Token peek() {
        return tokens.get(pos);
    }

    private Token next() {
        Token t = tokens.get(pos);
        if (t.kind != Kind.END) pos++;
        return t;
    }

    private boolean accept(String punct) {
        if (peek().is(punct)) {
            pos++;
            return true;
        }
        return false;
    }

    private void expect(String punct, String where) {
        Token t = next();
        if (!t.is(punct)) throw error(t.line, "expected '" + punct + "' " + where + ", not " + t.describe() + ".");
    }

    private GrammarError error(int line, String message) {
        return new GrammarError(file, line, message);
    }
}
