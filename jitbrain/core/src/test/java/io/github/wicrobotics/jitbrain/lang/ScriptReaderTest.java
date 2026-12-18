package io.github.wicrobotics.jitbrain.lang;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import io.github.wicrobotics.jitbrain.TestFiles;
import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.mapping.MappingReader;
import io.github.wicrobotics.jitbrain.plan.Constraint;
import io.github.wicrobotics.jitbrain.plan.Plan;
import io.github.wicrobotics.jitbrain.plan.Step;
import io.github.wicrobotics.jitbrain.util.Problem;
import io.github.wicrobotics.jitbrain.util.ScriptError;

public class ScriptReaderTest {
    private static final Mapping MAPPING = MappingReader.read(TestFiles.read("mapping.xml"), "mapping.xml");

    /** Everything a valid script needs above its steps; the steps start on line 9. */
    private static final String HEAD = "jitbrain: 1\n"
            + "start: {x: 0, y: 0, heading: 0}\n"
            + "points:\n"
            + "  hive: {x: 72, y: 130}\n"
            + "paths:\n"
            + "  path-1: {to: {x: 10, y: 10}}\n"
            + "  path-2: {from: [10, 10], to: hive, curve: [[20, 20]], heading: {constant: 90}}\n"
            + "steps:\n";

    private static Plan read(String steps) {
        return ScriptReader.read(HEAD + steps, "auto.yaml", MAPPING);
    }

    private static List<Problem> problems(String script) {
        try {
            ScriptReader.read(script, "auto.yaml", MAPPING);
        } catch (ScriptError e) {
            return e.problems();
        }
        fail("the script was accepted:\n" + script);
        return null;
    }

    /** Asserts that the steps give exactly one error, on the given line, saying the given things. */
    private static void refuses(String steps, int line, String... fragments) {
        refusesScript(HEAD + steps, line, fragments);
    }

    private static void refusesScript(String script, int line, String... fragments) {
        List<Problem> found = problems(script);
        assertEquals(found.toString(), 1, found.size());
        Problem p = found.get(0);
        assertEquals(p.toString(), line, p.line);
        assertEquals("auto.yaml", p.file);
        for (String fragment : fragments) {
            assertTrue("expected \"" + fragment + "\" in: " + p, p.toString().contains(fragment));
        }
    }

    private static List<String> rules(Step step) {
        List<String> out = new ArrayList<>();
        for (Constraint c : step.constraints) {
            String text;
            if (c instanceof Constraint.After) {
                text = "after " + ((Constraint.After) c).step.id + delay(((Constraint.After) c).delay);
            } else if (c instanceof Constraint.With) {
                text = "with " + ((Constraint.With) c).step.id + delay(((Constraint.With) c).delay);
            } else if (c instanceof Constraint.AtTime) {
                text = "at-time " + ((Constraint.AtTime) c).seconds;
            } else if (c instanceof Constraint.AtLocation) {
                Constraint.AtLocation l = (Constraint.AtLocation) c;
                text = l.path != null ? "at " + l.path + " " + l.progress : "at " + l.x + "," + l.y + " within " + l.within;
            } else {
                text = "when " + (((Constraint.When) c).negate ? "not " : "") + ((Constraint.When) c).condition;
            }
            out.add(c.implicit ? "(" + text + ")" : text);
        }
        return out;
    }

    private static String delay(double d) {
        return d == 0 ? "" : " + " + d;
    }

    // ------------------------------------------------------------------ valid scripts

    @Test
    public void theExampleInTheLanguageDefinition() {
        Plan plan = ScriptReader.read(TestFiles.read("example.yaml"), "example.yaml", MAPPING);
        assertTrue(plan.warnings.toString(), plan.warnings.isEmpty());
        assertEquals("Blue Near", plan.name);
        assertEquals(6, plan.steps.size());   // the steps block itself plus five steps

        Step drive = plan.step("drive");
        Step spin = plan.step("spin");
        Step light = plan.steps.get(3);
        Step shoot = plan.steps.get(4);
        Step park = plan.steps.get(5);

        assertEquals("[(with steps)]", rules(drive).toString());
        // start-with replaces the default order: spin does not wait for drive to finish
        assertEquals("[(with steps), with drive + 0.5]", rules(spin).toString());
        assertEquals(2500.0, spin.number("rpm"), 0);
        assertEquals("shooter", spin.device);
        assertTrue(spin.takesTime);

        assertEquals("[(with steps), at path-1 0.8]", rules(light).toString());
        assertEquals(0.611, light.number("color"), 0);
        assertFalse(light.takesTime);

        assertEquals("[(with steps), when shooter-ready, after drive, after spin]", rules(shoot).toString());
        assertEquals(2, shoot.args.get("count"));
        assertEquals(2.0, shoot.waitAtMost, 0);
        assertEquals(3.0, shoot.runAtMost, 0);
        assertTrue(shoot.runIfLate);

        assertEquals("[(with steps), at-time 20.0]", rules(park).toString());
        assertEquals(Step.Kind.GO_TO, park.kind);
        assertEquals(30.0, park.number("y"), 0);
        assertEquals(Step.DRIVE, park.device);
    }

    @Test
    public void aStepStartsWhenTheOneAboveHasFinished() {
        Plan plan = read("  - follow: path-1\n  - wait: 500ms\n  - drop-pollen:\n");
        assertEquals("[(with steps)]", rules(plan.steps.get(1)).toString());
        assertEquals("[(with steps), (after step-1)]", rules(plan.steps.get(2)).toString());
        assertEquals("[(with steps), (after step-2)]", rules(plan.steps.get(3)).toString());
        assertEquals(0.5, plan.steps.get(2).number("seconds"), 0);
    }

    @Test
    public void whenAndBeforeKeepTheDefaultOrder() {
        Plan plan = read("  - follow: path-1\n"
                + "  - spin-up: 3000\n"
                + "    id: spin\n"
                + "    before: park\n"
                + "  - shoot-pollen:\n"
                + "    when: [shooter-ready, not jammed]\n"
                + "  - go-to: hive\n"
                + "    id: park\n");
        assertEquals("[(with steps), (after spin), when shooter-ready, when not jammed]",
                rules(plan.steps.get(3)).toString());
        assertEquals(1, plan.steps.get(3).args.get("count"));   // the default from the mapping file
        // park keeps "after the step above" and also waits for spin
        assertEquals("[(with steps), (after step-3), after spin]", rules(plan.step("park")).toString());
        assertEquals(72.0, plan.step("park").number("x"), 0);
    }

    @Test
    public void lateStepsAreSkippedUnlessToldToRun() {
        Plan plan = read("  - shoot-pollen:\n    when: shooter-ready\n    wait-at-most: 2s\n"
                + "  - shoot-pollen:\n    when: shooter-ready\n    wait-at-most: 2s\n    if-late: skip\n"
                + "  - shoot-pollen:\n    when: shooter-ready\n    wait-at-most: 2s\n    if-late: run\n");
        assertFalse(plan.steps.get(1).runIfLate);
        assertFalse(plan.steps.get(2).runIfLate);
        assertTrue(plan.steps.get(3).runIfLate);
        refuses("  - shoot-pollen:\n    if-late: run\n", 10, "\"if-late\" needs \"wait-at-most\"");
        refuses("  - shoot-pollen:\n    when: shooter-ready\n    wait-at-most: 2s\n    if-late: maybe\n",
                12, "\"if-late\" must be \"skip\" or \"run\"");
    }

    @Test
    public void blocks() {
        Plan plan = read("  - together:\n"
                + "      - follow: path-1\n"
                + "      - in-order:\n"
                + "          - wait: 1s\n"
                + "          - spin-up: {rpm: 2500}\n"
                + "    id: both\n"
                + "    run-at-most: 5s\n"
                + "  - drop-pollen\n");
        Step both = plan.step("both");
        assertEquals(Step.Kind.TOGETHER, both.kind);
        assertEquals(5.0, both.runAtMost, 0);
        assertEquals(2, both.children.size());
        // inside "together" nothing waits for its neighbour
        assertEquals("[(with both)]", rules(both.children.get(0)).toString());
        Step inner = both.children.get(1);
        assertEquals("[(with both)]", rules(inner).toString());
        assertEquals("[(with " + inner.id + ")]", rules(inner.children.get(0)).toString());
        assertEquals("[(with " + inner.id + "), (after " + inner.children.get(0).id + ")]",
                rules(inner.children.get(1)).toString());
        // "- drop-pollen" without a colon is the same as "- drop-pollen:"
        assertEquals("[(with steps), (after both)]", rules(plan.steps.get(plan.steps.size() - 1)).toString());
    }

    @Test
    public void repeatUnrollsAndKeepsIdsInsideOnePass() {
        Plan plan = read("  - repeat:\n"
                + "      times: 3\n"
                + "      steps:\n"
                + "        - spin-up: 2500\n"
                + "          id: spin\n"
                + "        - shoot-pollen:\n"
                + "          start-after: spin + 0.2s\n"
                + "    id: volley\n"
                + "  - stop:\n"
                + "    start-after: volley\n");
        Step volley = plan.step("volley");
        assertEquals(6, volley.children.size());
        assertNotNull(plan.step("spin#2"));
        // pass 2 starts after pass 1's last step, and its shot refers to its own spin
        assertEquals("[(with volley), (after " + volley.children.get(1).id + ")]", rules(plan.step("spin#2")).toString());
        assertEquals("[(with volley), after spin#2 + 0.2]", rules(volley.children.get(3)).toString());

        refuses("  - repeat:\n      times: 2\n      steps:\n        - spin-up: 2500\n          id: spin\n"
                        + "  - stop:\n    start-after: spin\n",
                15, "\"start-after\" names the step \"spin\"", "inside a \"repeat\"");
        refuses("  - repeat: {times: 0, steps: [stop]}\n", 9, "\"times\" must be a whole number from 1 to 100");
    }

    @Test
    public void coreCommandArguments() {
        Plan plan = read("  - follow: {path: path-2, hold-end: false}\n"
                + "  - go-to: [5, 6]\n"
                + "  - go-to: {point: hive, heading: 180}\n"
                + "  - translate: {forward: 10}\n"
                + "  - translate: {dy: -4}\n"
                + "  - rotate: -90\n"
                + "  - rotate: {to: 180, tolerance: 1}\n"
                + "  - hold:\n"
                + "  - hold: {x: 1, y: 2, heading: 3}\n"
                + "  - stop\n"
                + "  - wait: 2\n"
                + "  - log: \"ready: go\"\n");
        List<Step> s = plan.root.children;
        assertEquals(Boolean.FALSE, s.get(0).args.get("hold-end"));
        assertEquals(6.0, s.get(1).number("y"), 0);
        assertFalse(s.get(1).has("heading"));
        assertEquals(180.0, s.get(2).number("heading"), 0);
        assertEquals(130.0, s.get(2).number("y"), 0);
        assertEquals(10.0, s.get(3).number("forward"), 0);
        assertEquals(0.0, s.get(3).number("left"), 0);
        assertEquals(-4.0, s.get(4).number("dy"), 0);
        assertEquals(-90.0, s.get(5).number("by"), 0);
        assertEquals(2.0, s.get(5).number("tolerance"), 0);
        assertEquals(180.0, s.get(6).number("to"), 0);
        assertEquals(1.0, s.get(6).number("tolerance"), 0);
        assertTrue(s.get(7).args.isEmpty());
        assertEquals(3.0, s.get(8).number("heading"), 0);
        assertFalse(s.get(9).takesTime);
        assertEquals(2.0, s.get(10).number("seconds"), 0);
        assertEquals("ready: go", s.get(11).args.get("text"));
        for (int i = 0; i <= 9; i++) assertEquals(Step.DRIVE, s.get(i).device);
        assertNull(s.get(10).device);
    }

    @Test
    public void placesOnTheField() {
        Plan plan = read("  - follow: path-1\n"
                + "  - light: blue\n    at-location: {x: 5, y: 5}\n"
                + "  - light: red\n    at-location: {point: hive, within: 6}\n"
                + "  - light: 0.5\n    at-location: {path: path-1, progress: 1}\n");
        assertEquals("[(with steps), at 5.0,5.0 within 3.0]", rules(plan.steps.get(2)).toString());
        assertEquals("[(with steps), at 72.0,130.0 within 6.0]", rules(plan.steps.get(3)).toString());
        assertEquals(0.5, plan.steps.get(4).number("color"), 0);
    }

    @Test
    public void withoutAMappingOnlyTheLanguageIsChecked() {
        Plan plan = ScriptReader.read(HEAD + "  - launch: {power: 0.7}\n    when: ready\n", "a.yaml", null);
        assertEquals(0.7, plan.steps.get(1).number("power"), 0);
        try {
            ScriptReader.read(HEAD + "  - launch:\n    start-afer: x\n", "a.yaml", null);
            fail();
        } catch (ScriptError e) {
            assertTrue(e.getMessage(), e.getMessage().contains("line 10"));
        }
    }

    @Test
    public void warnings() {
        Plan plan = read("  - shoot-pollen:\n    wait-at-most: 2s\n");
        assertEquals(1, plan.warnings.size());
        assertEquals(10, plan.warnings.get(0).line);
        assertTrue(plan.warnings.get(0).toString().contains("\"wait-at-most\" has no effect here"));
        assertEquals(1, ScriptReader.read("jitbrain: 1\nstart: {x: 0, y: 0, heading: 0}\nsteps:\n", "a.yaml", MAPPING)
                .warnings.size());
    }

    // ------------------------------------------------------------------ mistakes

    @Test
    public void unknownWordsGetASuggestion() {
        refuses("  - follow: path-1\n  - shot: {count: 2}\n", 10,
                "auto.yaml line 10: unknown command \"shot\".", "Did you mean \"shoot-pollen\"?");
        refuses("  - folow: path-1\n", 9, "unknown command \"folow\"", "Did you mean \"follow\"?");
        refuses("  - follow: path-1\n    start-afer: x\n", 10, "Did you mean \"start-after\"?");
        refuses("  - follow: path-3\n", 9, "there is no path called \"path-3\"", "Did you mean \"path-");
        refuses("  - shoot-pollen:\n    when: shooter-redy\n", 10, "unknown condition \"shooter-redy\"",
                "Did you mean \"shooter-ready\"?");
        refuses("  - light: purple\n", 9, "\"purple\" is not a valid value for \"color\"", "Known values: off, blue, red.");
        refuses("  - light: bleu\n", 9, "Did you mean \"blue\"?");
        refuses("  - spin-up: {rmp: 2500}\n", 9, "\"spin-up\" has no parameter \"rmp\"", "Did you mean \"rpm\"?");
        refuses("  - go-to: hvie\n", 9, "there is no point called \"hvie\"", "Did you mean \"hive\"?");
        refuses("  - xyzzy:\n", 9, "unknown command \"xyzzy\"", "Commands for this robot are defined in mapping.xml.");
    }

    @Test
    public void valuesAreChecked() {
        refuses("  - spin-up: {rpm: 9000}\n", 9, "\"rpm\" is 9000, which is above the maximum 6000");
        refuses("  - spin-up:\n", 9, "\"spin-up\" needs \"rpm\"", "For example: spin-up: {rpm: 0}");
        refuses("  - spin-up: fast\n", 9, "\"fast\" is not a valid value for \"rpm\" (a number)");
        refuses("  - shoot-pollen: {count: 1.5}\n", 9, "not a valid value for \"count\" (a whole number)");
        refuses("  - shoot-pollen: {count: 0}\n", 9, "below the minimum 1");
        refuses("  - drop-pollen: 3\n", 9, "\"drop-pollen\" takes no value");
        refuses("  - wait: soon\n", 9, "\"wait\" needs a length of time", "2s, 0.5s or 500ms");
        refuses("  - follow: {path: path-1, hold-end: yes}\n", 9, "\"hold-end\" must be true or false");
        refuses("  - rotate: {by: 90, to: 180}\n", 9, "exactly one of \"by\"");
        refuses("  - translate: {forward: 1, dx: 2}\n", 9, "mixes robot directions");
        refuses("  - go-to: {x: 1}\n", 9, "needs \"y\"");
        refuses("  - follow: path-1\n    run-at-most: -1s\n", 10, "\"run-at-most\" needs a length of time");
        refuses("  - follow: path-1\n    at-location: {path: path-1, progress: 1.5}\n", 10, "between 0");
    }

    @Test
    public void stepShape() {
        refuses("  - follow: path-1\n    wait: 1s\n", 10, "a step can have only one command", "\"follow\" and \"wait\"",
                "Start a new step with a dash before \"wait\"");
        refuses("  - id: x\n", 9, "this step has no command");
        refuses("  - [1, 2]\n", 9, "a step must be a command");
        refuses("  - follow: path-1\n    id: Drive\n", 10, "is not a valid id");
        refuses("  - follow: path-1\n    id: a\n  - wait: 1s\n    id: a\n", 12, "the id \"a\" is already used on line 9");
        refuses("  - follow: path-1\n    start-after: nobody\n", 10, "names the step \"nobody\", which does not exist",
                "Give the other step \"id: nobody\"");
        refuses("  - follow: path-1\n    id: a\n    start-after: a\n", 11, "a step cannot wait for itself");
        refuses("  - follow: path-1\n    id: a\n  - stop:\n    before: a + 1s\n", 12, "\"before\" cannot have a delay");
        refuses("  - follow: path-1\n    id: a\n  - stop:\n    start-after: a + soon\n", 12, "is not a length of time");
    }

    @Test
    public void stepsThatWaitForEachOtherAreRefused() {
        refuses("  - follow: path-1\n    id: a\n    start-after: b\n"
                        + "  - wait: 1s\n    id: b\n    start-after: a\n",
                11, "wait for each other in a circle", "\"a\" (follow, line 9)", "\"b\" (wait, line 12)");
        // a step cannot wait for the block it is inside to finish
        refuses("  - together:\n      - wait: 1s\n        start-after: block\n    id: block\n",
                11, "wait for each other in a circle");
        // "before" the step above, which by default order comes first
        refuses("  - follow: path-1\n    id: a\n  - wait: 1s\n    before: a\n", 12, "in a circle");
    }

    @Test
    public void oneMechanismCannotStartTwoThingsAtOnce() {
        refuses("  - together:\n      - follow: path-1\n      - go-to: hive\n", 11,
                "\"go-to\" and \"follow\" (line 10) would start at the same moment", "the drive");
        refuses("  - spin-up: 2500\n    id: a\n  - spin-up: 3000\n    start-with: a\n", 11,
                "would start at the same moment", "\"shooter\"");
        // a delay, or different mechanisms, is fine
        read("  - spin-up: 2500\n    id: a\n  - spin-up: 3000\n    start-with: a + 1s\n");
        read("  - together:\n      - follow: path-1\n      - spin-up: 2500\n      - light: blue\n");
    }

    @Test
    public void locationsMustBeReachable() {
        refuses("  - light: blue\n    at-location: {path: path-2, progress: 0.5}\n", 10,
                "no step follows that path");
        refuses("  - light: blue\n    at-location: {path: nope, progress: 0.5}\n", 10, "there is no path called \"nope\"");
    }

    @Test
    public void sectionsAreChecked() {
        refusesScript("start: {x: 0, y: 0, heading: 0}\nsteps: []\n", 1, "which language version",
                "Add \"jitbrain: 1\" as the first line.");
        refusesScript("jitbrain: 2\nstart: {x: 0, y: 0, heading: 0}\nsteps: []\n", 1, "language version \"2\"");
        refusesScript("jitbrain: 1\nsteps: []\n", 1, "where the robot starts");
        refusesScript("jitbrain: 1\nstart: {x: 0, y: 0}\nsteps: []\n", 2, "\"start\" needs \"heading\"");
        refusesScript("jitbrain: 1\nstart: {x: 0, y: 0, heading: 0}\n", 1, "no \"steps:\" section");
        refusesScript("jitbrain: 1\nstart: {x: 0, y: 0, heading: 0}\nstep: []\nsteps: []\n", 3,
                "unknown section \"step\"", "Did you mean \"steps\"?");
        refusesScript("- follow: x\n", 1, "must be made of \"key: value\" lines");
    }

    @Test
    public void pathsAreChecked() {
        String top = "jitbrain: 1\nstart: {x: 0, y: 0, heading: 0}\nsteps: []\npaths:\n";
        refusesScript(top + "  a: {from: [0, 0]}\n", 5, "the path \"a\" needs \"to:\"");
        refusesScript(top + "  a: {to: [1, 1], curve: [[2, 2]], through: [[3, 3]]}\n", 5, "both \"curve\" and \"through\"");
        refusesScript(top + "  a: {to: [1, 1], heading: sideways}\n", 5, "unknown heading \"sideways\"", "reverse-tangent");
        refusesScript(top + "  a: {to: [1, 1], heading: {linear: [90]}}\n", 5, "two headings in degrees");
        refusesScript(top + "  a:\n    to: [1, 1]\n    heading:\n      - {until: 0.5, heading: tangent}\n", 8,
                "the last heading piece must have \"until: 1\"");
        refusesScript(top + "  a:\n    to: [1, 1]\n    heading:\n      - {until: 0.5, heading: tangent}\n"
                + "      - {until: 0.4, heading: tangent}\n", 9, "must grow from piece to piece");
        refusesScript(top + "  a: {to: [1, 1], speed: 3}\n", 5, "the path \"a\" has no \"speed\"");
        refusesScript(top + "  A: {to: [1, 1]}\n", 5, "is not a valid path name");
        refusesScript(top + "  a:\n    segments:\n      - {to: [1, 1]}\n      - {from: [5, 5], to: [2, 2]}\n", 8,
                "only the first segment may have \"from\"");
        ScriptReader.read(top + "  a:\n    heading: {linear: [0, 90]}\n    segments:\n      - {to: [1, 1]}\n"
                + "      - {to: [2, 2], curve: [[3, 3]]}\n", "auto.yaml", MAPPING);
    }

    @Test
    public void yamlRulesAreEnforced() {
        refuses("  - follow: path-1\n\t- wait: 1s\n", 10, "indented with a tab", "Use spaces");
        refuses("  - follow: path-1\n    id: a\n    id: b\n", 11, "\"id\" is written twice");
        refuses("  - follow: &p path-1\n", 9, "anchors and aliases");
        refuses("  - follow: path-1\n   id: a\n", 10, "not valid YAML");
        refuses("  - stop   # done\n    at-time: 20s\n", 9, "\"stop\" has options below it, so it needs a colon",
                "Write \"- stop:\".");
        refusesScript("jitbrain: 1\n---\njitbrain: 1\n", 2, "not valid YAML");
    }

    @Test
    public void everyMistakeIsReportedNotJustTheFirst() {
        List<Problem> found = problems(HEAD + "  - folow: path-1\n  - spin-up: {rpm: 9000}\n  - wait: soon\n");
        assertEquals(found.toString(), 3, found.size());
        assertEquals(9, found.get(0).line);
        assertEquals(10, found.get(1).line);
        assertEquals(11, found.get(2).line);
    }

    @Test
    public void driveCommandsNeedADrive() {
        Mapping noDrive = MappingReader.read("<jitbrain version=\"1\"/>", "mapping.xml");
        try {
            ScriptReader.read(HEAD + "  - follow: path-1\n", "auto.yaml", noDrive);
            fail();
        } catch (ScriptError e) {
            assertTrue(e.getMessage(), e.getMessage().contains("the mapping file has no <drive>"));
        }
        ScriptReader.read(HEAD + "  - wait: 1s\n", "auto.yaml", noDrive);
    }
}
