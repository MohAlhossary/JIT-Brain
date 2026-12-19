package io.github.wicrobotics.jitbrain.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import io.github.wicrobotics.jitbrain.utils.Grammar.Choice;
import io.github.wicrobotics.jitbrain.utils.Grammar.Element;
import io.github.wicrobotics.jitbrain.utils.Grammar.Entry;
import io.github.wicrobotics.jitbrain.utils.Grammar.ListExpr;
import io.github.wicrobotics.jitbrain.utils.Grammar.Literal;
import io.github.wicrobotics.jitbrain.utils.Grammar.MapExpr;
import io.github.wicrobotics.jitbrain.utils.Grammar.Ref;

public class GrammarParserTest {
    private static Grammar parse(String text) {
        return GrammarParser.parse("test.ebnf", text);
    }

    private static void refuses(String text, int line, String part) {
        try {
            parse(text);
            fail("accepted: " + text);
        } catch (GrammarError e) {
            assertEquals(e.getMessage(), line, e.line);
            assertTrue(e.getMessage(), e.getMessage().contains(part));
        }
    }

    @Test
    public void readsMapsWithOptionalKeysDefaultsVariableKeysAndSpreads() {
        Grammar g = parse("# a comment\n# on two lines\n"
                + "step = { \"wait\": number, \"note\"?: text = \"none\", name*: bool, ...rules } ;\n"
                + "rules = { \"id\"?: name } ;\n"
                + "name = /[a-z]+/ ;\n");
        assertEquals("a comment on two lines", g.rule("step").comment);
        MapExpr map = (MapExpr) g.rule("step").expr;
        Entry wait = map.entries.get(0);
        assertEquals("wait", wait.key);
        assertFalse(wait.optional);
        Entry note = map.entries.get(1);
        assertTrue(note.optional);
        assertEquals("none", note.fallback.value);
        Entry named = map.entries.get(2);
        assertNull(named.key);
        assertEquals("name", named.keyRule.name);
        assertTrue(named.repeated);
        assertEquals("rules", map.spreads.get(0).name);
        assertEquals("", g.rule("rules").comment);
    }

    @Test
    public void readsListsChoicesAndLiterals() {
        Grammar g = parse("a = [ number* ] | [ number+ ] | [ number, number ] | \"w\" | 1 | true | (b | nothing) ;\n"
                + "b = text ;");
        Choice c = (Choice) g.rule("a").expr;
        assertEquals(7, c.options.size());
        assertEquals(0, ((ListExpr) c.options.get(0)).min);
        assertEquals(1, ((ListExpr) c.options.get(1)).min);
        assertEquals(2, ((ListExpr) c.options.get(2)).fixed.size());
        assertEquals("w", ((Literal) c.options.get(3)).value);
        assertEquals(1.0, ((Literal) c.options.get(4)).value);
        assertEquals(Boolean.TRUE, ((Literal) c.options.get(5)).value);
        assertEquals(2, ((Choice) c.options.get(6)).options.size());
    }

    @Test
    public void readsElements() {
        Grammar g = parse("root = <root version: 1> item* ;\n"
                + "item = <item name: text, type?: kind = \"a\", done-when?: text/> ;\n"
                + "kind = \"a\" | \"b\" ;");
        Element root = (Element) g.rule("root").expr;
        assertEquals("root", root.tag);
        assertEquals(0, root.min);
        assertEquals("item", ((Ref) root.children).name);
        Element item = (Element) g.rule("item").expr;
        assertNull(item.children);
        assertEquals(3, item.attributes.size());
        assertEquals("done-when", item.attributes.get(2).key);
        assertEquals("a", item.attributes.get(1).fallback.value);
    }

    @Test
    public void readsOnlyTheEbnfBlocksOfMarkdownAndKeepsTheirLineNumbers() {
        String md = "# Title\n\nSome text with = and ; in it.\n\n```ebnf\na = b ;\n```\n\n```\nnot = read ;\n```\n";
        Grammar g = GrammarParser.parse("GRAMMAR.md", md + "```ebnf\nb = text ;\n```\n");
        assertEquals(2, g.rules.size());
        assertEquals(6, g.rule("a").line);
        try {
            GrammarParser.parse("GRAMMAR.md", "intro\n\n```ebnf\na = missing ;\n```\n");
            fail();
        } catch (GrammarError e) {
            assertEquals(4, e.line);
        }
    }

    @Test
    public void reportsMistakesWithTheirLine() {
        refuses("a = b ;", 1, "no rule called \"b\"");
        refuses("a = text ;\n\na = number ;", 3, "defined twice");
        refuses("a = { \"x\": number, \"x\": text } ;", 1, "\"x\" appears twice");
        refuses("a = { \"x\": number, ...b } ;\nb = { \"x\"?: text } ;", 1, "both in this map and in \"b\"");
        refuses("a = { ...b } ;\nb = text ;", 1, "must name a rule that is a single map");
        refuses("a = { \"x\": number = 3 } ;", 1, "only an optional key");
        refuses("a = { \"x\"?: number = 3 } ;\nb = { \"x\"?: number = 4 } ;", 2, "a key can have only one default");
        refuses("a = /[a-z/ ;", 1, "is not valid");
        refuses("a = <a> b* ;\nb = text ;", 1, "<a> can only hold elements");
        refuses("a = <x/> ;\nb = <x/> ;", 2, "<x> is defined twice");
        refuses("a = { \"x\": number ;", 1, "expected '}'");
        refuses("a = text", 1, "expected ';'");
        refuses("number = text ;", 1, "built in");
        refuses("a = \"open ;", 1, "not closed");
    }
}
