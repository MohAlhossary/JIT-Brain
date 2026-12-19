package io.github.wicrobotics.jitbrain.utils;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

public class LanguageGeneratorTest {
    private static String generate(String grammar) {
        return LanguageGenerator.generate(GrammarParser.parse("test.ebnf", grammar), "test.ebnf");
    }

    private static void has(String java, String line) {
        assertTrue("missing: " + line + "\n" + java, java.contains(line));
    }

    @Test
    public void turnsEachKindOfRuleIntoConstants() {
        String java = generate("# The version.\nversion = 1 ;\n"
                + "name = /[a-z]+\\d/ ;\n"
                + "kind = \"a\" | \"b-c\" ;\n"
                + "pose = { \"x\": number, \"y\"?: number = 3 } ;\n"
                + "step = { \"go\": pose, ...rules } | { \"stop\": nothing, ...rules } ;\n"
                + "rules = { \"id\"?: name, \"hold-end\"?: bool = true } ;\n"
                + "all = pose | rules ;\n"
                + "root = <top version: version> item* ;\n"
                + "item = thing | other ;\n"
                + "thing = <thing id: name, type?: kind = \"a\"/> ;\n"
                + "other = <other/> ;\n");
        has(java, "/** The version. (rule {@code version}) */");
        has(java, "public static final int VERSION = 1;");
        has(java, "public static final String NAME_PATTERN = \"[a-z]+\\\\d\";");
        has(java, "public static final Set<String> KIND_WORDS = words(\"a\", \"b-c\");");
        has(java, "public static final Set<String> POSE_KEYS = words(\"x\", \"y\");");
        // keys brought in with ... are not the rule's own
        has(java, "public static final Set<String> STEP_KEYS = words(\"go\", \"stop\");");
        // a rule made of rules collects their keys
        has(java, "public static final Set<String> ALL_KEYS = words(\"x\", \"y\", \"id\", \"hold-end\");");
        has(java, "public static final String ROOT_TAG = \"top\";");
        has(java, "public static final Set<String> ITEM_TAGS = words(\"thing\", \"other\");");
        has(java, "public static final double DEFAULT_Y = 3.0;");
        has(java, "public static final boolean DEFAULT_HOLD_END = true;");
        has(java, "public static final String DEFAULT_TYPE = \"a\";");
        has(java, "\"top\", words(\"version\"),");
        has(java, "\"thing\", words(\"id\", \"type\"),");
        has(java, "\"other\", words());");
        has(java, "\"top\", words(\"thing\", \"other\"));");
        // an element whose tag is its rule's name needs no _TAG constant
        assertFalse(java.contains("THING_TAG"));
    }

    @Test
    public void refusesTwoRulesThatWouldBecomeOneConstant() {
        try {
            generate("a-b = { \"x\": number } ;\nc = text ;\na-b-keys = \"y\" ;");
            fail();
        } catch (GrammarError e) {
            assertTrue(e.getMessage(), e.getMessage().contains("A_B_KEYS"));
            assertTrue(e.getMessage(), e.line == 3);
        }
    }
}
