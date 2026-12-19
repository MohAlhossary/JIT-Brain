package io.github.wicrobotics.jitbrain.mapping;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.List;

import io.github.wicrobotics.jitbrain.TestFiles;
import io.github.wicrobotics.jitbrain.util.Problem;
import io.github.wicrobotics.jitbrain.util.ScriptError;

public class MappingReaderTest {
    private static void refuses(String body, int line, String... fragments) {
        List<Problem> found;
        try {
            MappingReader.read("<jitbrain version=\"1\">\n" + body + "</jitbrain>\n", "mapping.xml");
            fail("accepted:\n" + body);
            return;
        } catch (ScriptError e) {
            found = e.problems();
        }
        assertEquals(found.toString(), 1, found.size());
        assertEquals(found.toString(), line, found.get(0).line);
        for (String fragment : fragments) {
            assertTrue("expected \"" + fragment + "\" in: " + found.get(0), found.get(0).toString().contains(fragment));
        }
    }

    @Test
    public void readsDevicesConditionsAndCommands() {
        Mapping m = MappingReader.read(TestFiles.read("mapping.xml"), "mapping.xml");
        assertEquals("[drive, shooter, midbrain, rgb]", m.devices.keySet().toString());
        assertEquals("example.Drive", m.drive().className);
        assertTrue(m.devices.get("rgb").isHardware());
        assertEquals("rgbIndicator", m.devices.get("rgb").config);
        assertEquals("servo", m.devices.get("rgb").kind);
        assertEquals("atSpeed", m.conditions.get("shooter-ready").method);

        CommandDef spin = m.commands.get("spin-up");
        assertEquals("shooter-ready", spin.doneWhen);
        assertEquals("idle", spin.cancel);
        assertTrue(spin.takesTime());
        assertEquals(6000.0, spin.param("rpm").max, 0);
        assertTrue(spin.param("rpm").isRequired());

        ParamDef count = m.commands.get("shoot-pollen").param("count");
        assertEquals("int", count.type);
        assertEquals(1, count.defaultValue);
        assertFalse(count.isRequired());

        CommandDef light = m.commands.get("light");
        assertFalse(light.takesTime());
        assertNull(light.doneWhen);
        assertEquals(0.611, (Double) light.param("color").values.get("blue"), 0);
        assertTrue(m.commands.get("drop-pollen").params.isEmpty());
    }

    @Test
    public void mistakesAreReportedWithTheirLine() {
        refuses("<device id=\"a\" class=\"x.A\"/>\n<command name=\"follow\" device=\"a\" method=\"m\"/>\n", 3,
                "\"follow\" is a word of the language itself");
        refuses("<command name=\"go\" device=\"arm\" method=\"m\"/>\n", 2, "the device \"arm\" is not defined");
        refuses("<device id=\"arm\" class=\"x.A\"/>\n<command name=\"go\" device=\"amr\" method=\"m\"/>\n", 3,
                "Did you mean \"arm\"?");
        refuses("<device id=\"a\" class=\"x.A\"/>\n<device id=\"a\" class=\"x.B\"/>\n", 3, "used twice (first on line 2)");
        refuses("<device id=\"drive\" class=\"x.A\"/>\n", 2, "reserved for the <drive> element");
        refuses("<drive class=\"x.A\"/>\n<drive class=\"x.B\"/>\n", 3, "only one <drive>");
        refuses("<device id=\"a\"/>\n", 2, "<device> needs class=\"...\"");
        refuses("<servo id=\"s\"/>\n", 2, "<servo> needs config=\"...\"");
        refuses("<device id=\"a\" class=\"x.A\"/>\n<command name=\"go\" device=\"a\" method=\"m\" done-when=\"up\"/>\n", 3,
                "done-when names the condition \"up\", which is not defined");
        refuses("<device id=\"a\" class=\"x.A\"/>\n<command name=\"go\" device=\"a\" method=\"m\">\n"
                + "<param name=\"p\" type=\"float\"/>\n</command>\n", 4, "unknown parameter type \"float\"", "double, int, boolean, string");
        refuses("<device id=\"a\" class=\"x.A\"/>\n<command name=\"go\" device=\"a\" method=\"m\">\n"
                + "<param name=\"p\" min=\"0\" max=\"1\" default=\"2\"/>\n</command>\n", 4, "the default (2) is above the maximum 1");
        refuses("<device id=\"a\" class=\"x.A\"/>\n<command name=\"go\" device=\"a\" method=\"m\">\n"
                + "<param name=\"p\" type=\"int\">\n<value name=\"hi\" is=\"1.5\"/>\n</param>\n</command>\n", 5,
                "\"1.5\" is not a valid int");
        refuses("<device id=\"a\" class=\"x.A\"/>\n<command name=\"Go\" device=\"a\" method=\"m\"/>\n", 3,
                "is not a valid command name");
        refuses("<gadget id=\"a\"/>\n", 2, "unknown element <gadget>");
    }

    @Test
    public void aMisspelledAttributeGetsASuggestion() {
        try {
            MappingReader.read("<jitbrain version=\"1\">\n<device id=\"a\" class=\"x.A\"/>\n"
                    + "<command name=\"go\" device=\"a\" metod=\"m\"/>\n</jitbrain>", "mapping.xml");
            fail();
        } catch (ScriptError e) {
            assertTrue(e.getMessage(), e.getMessage().contains(
                    "mapping.xml line 3: <command> has no attribute \"metod\". Did you mean \"method\"?"));
        }
    }

    @Test
    public void severalMistakesAreReportedTogether() {
        try {
            MappingReader.read("<jitbrain version=\"1\">\n<device id=\"a\"/>\n<servo id=\"b\"/>\n</jitbrain>", "mapping.xml");
            fail();
        } catch (ScriptError e) {
            assertEquals(2, e.problems().size());
        }
    }

    @Test
    public void brokenXmlAndWrongVersions() {
        try {
            MappingReader.read("<jitbrain version=\"1\">\n<device id=\"a\"\n</jitbrain>", "mapping.xml");
            fail();
        } catch (ScriptError e) {
            assertTrue(e.getMessage(), e.getMessage().contains("not valid XML"));
            assertTrue(e.problems().get(0).line >= 2);
        }
        for (String xml : new String[]{"<jitbrain/>", "<jitbrain version=\"2\"/>", "<robot version=\"1\"/>"}) {
            try {
                MappingReader.read(xml, "mapping.xml");
                fail(xml);
            } catch (ScriptError e) {
                assertEquals(1, e.problems().get(0).line);
            }
        }
    }

    @Test
    public void theOutermostElementHasOnlyTheAttributesTheGrammarGivesIt() {
        try {
            MappingReader.read("<jitbrain version=\"1\" verison=\"1\"/>", "mapping.xml");
            fail();
        } catch (ScriptError e) {
            assertTrue(e.getMessage(), e.getMessage().contains("<jitbrain> has no attribute \"verison\""));
            assertTrue(e.getMessage(), e.getMessage().contains("Did you mean \"version\"?"));
        }
    }
}
