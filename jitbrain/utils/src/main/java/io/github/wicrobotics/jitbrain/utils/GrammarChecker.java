package io.github.wicrobotics.jitbrain.utils;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.PatternSyntaxException;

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
 * Checks what the parser cannot see one token at a time: every rule that is used is defined,
 * {@code ...rule} names a map, no map has a key twice, regular expressions compile, an element's
 * children are elements, no two elements share a tag, and no key has two different defaults.
 */
final class GrammarChecker {
    private final String file;
    private final Grammar grammar;
    private final Map<String, Element> tags = new HashMap<>();
    private final Map<String, Entry> defaults = new HashMap<>();

    private GrammarChecker(String file, Grammar grammar) {
        this.file = file;
        this.grammar = grammar;
    }

    static void check(String file, Grammar grammar) {
        GrammarChecker checker = new GrammarChecker(file, grammar);
        for (Rule rule : grammar.rules.values()) checker.expr(rule.expr);
    }

    private void expr(Expr e) {
        if (e instanceof Choice) {
            for (Expr option : ((Choice) e).options) expr(option);
        } else if (e instanceof Ref) {
            ref((Ref) e);
        } else if (e instanceof Grammar.Pattern) {
            try {
                java.util.regex.Pattern.compile(((Grammar.Pattern) e).regex);
            } catch (PatternSyntaxException ex) {
                throw error(e.line, "the regular expression /" + ((Grammar.Pattern) e).regex + "/ is not valid: "
                        + ex.getDescription() + ".");
            }
        } else if (e instanceof ListExpr) {
            ListExpr list = (ListExpr) e;
            if (list.item != null) expr(list.item);
            for (Expr item : list.fixed) expr(item);
        } else if (e instanceof MapExpr) {
            map((MapExpr) e);
        } else if (e instanceof Element) {
            element((Element) e);
        }
        // a Literal needs no check
    }

    private void ref(Ref ref) {
        if (Grammar.BUILT_IN.contains(ref.name)) return;
        if (grammar.rule(ref.name) == null) {
            throw error(ref.line, "there is no rule called \"" + ref.name + "\".");
        }
    }

    private void map(MapExpr map) {
        Set<String> keys = new LinkedHashSet<>();
        for (Entry entry : map.entries) {
            if (entry.keyRule != null) ref(entry.keyRule);
            else if (!keys.add(entry.key)) throw error(entry.line, "the key \"" + entry.key + "\" appears twice in this map.");
            expr(entry.value);
            fallback(entry);
        }
        for (Ref spread : map.spreads) {
            ref(spread);
            if (Grammar.BUILT_IN.contains(spread.name) || !(grammar.rule(spread.name).expr instanceof MapExpr)) {
                throw error(spread.line, "\"..." + spread.name + "\" must name a rule that is a single map.");
            }
            for (Entry other : ((MapExpr) grammar.rule(spread.name).expr).entries) {
                if (other.key != null && !keys.add(other.key)) {
                    throw error(spread.line, "the key \"" + other.key + "\" is both in this map and in \"" + spread.name + "\".");
                }
            }
        }
    }

    private void element(Element element) {
        Element before = tags.put(element.tag, element);
        if (before != null && before != element) {
            throw error(element.line, "the element <" + element.tag + "> is defined twice (first on line " + before.line + ").");
        }
        for (Entry attribute : element.attributes) {
            expr(attribute.value);
            fallback(attribute);
        }
        if (element.children != null) {
            expr(element.children);
            onlyElements(element.children, element, new LinkedHashSet<String>());
        }
    }

    /** What an element holds must come down to elements, through choices and rule names. */
    private void onlyElements(Expr e, Element parent, Set<String> seen) {
        if (e instanceof Element) return;
        if (e instanceof Choice) {
            for (Expr option : ((Choice) e).options) onlyElements(option, parent, seen);
            return;
        }
        if (e instanceof Ref && grammar.rule(((Ref) e).name) != null) {
            if (seen.add(((Ref) e).name)) onlyElements(grammar.rule(((Ref) e).name).expr, parent, seen);
            return;
        }
        throw error(parent.line, "<" + parent.tag + "> can only hold elements, and what line " + e.line + " gives is not one.");
    }

    private void fallback(Entry entry) {
        if (entry.fallback == null) return;
        Entry before = defaults.get(entry.key);
        if (before == null) {
            defaults.put(entry.key, entry);
        } else if (!before.fallback.value.equals(entry.fallback.value)) {
            throw error(entry.line, "\"" + entry.key + "\" has the default " + show(entry.fallback)
                    + " here but " + show(before.fallback) + " on line " + before.line
                    + "; a key can have only one default, because it becomes one constant.");
        }
    }

    private static String show(Literal literal) {
        return literal.isWord() ? "\"" + literal.value + "\"" : String.valueOf(literal.value);
    }

    private GrammarError error(int line, String message) {
        return new GrammarError(file, line, message);
    }
}
