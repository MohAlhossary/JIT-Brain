package io.github.wicrobotics.jitbrain.convert;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import io.github.wicrobotics.jitbrain.TestFiles;
import io.github.wicrobotics.jitbrain.lang.ScriptReader;
import io.github.wicrobotics.jitbrain.plan.HeadingSpec;
import io.github.wicrobotics.jitbrain.plan.PathSpec;
import io.github.wicrobotics.jitbrain.plan.Plan;
import io.github.wicrobotics.jitbrain.plan.Step;

public class VisualizerConverterTest {
    private static final String SAMPLE = TestFiles.read("blue-sample.pp.json");
    private static final String FEATURES = TestFiles.read("visualizer-features.pp.json");

    private static Plan read(String yaml) {
        return ScriptReader.read(yaml, "test.yaml", null);
    }

    /** The real drawing must give exactly the numbers of the hand-written AutoPathMerc. */
    @Test
    public void sampleDrawingMatchesTheHandWrittenAuto() {
        VisualizerConverter.Result result = VisualizerConverter.convert(SAMPLE, "path.pp.json", "Blue Near");
        assertTrue(result.notes.toString(), result.notes.isEmpty());
        Plan plan = read(result.yaml);

        assertEquals("Blue Near", plan.name);
        assertEquals(56, plan.start.x, 0);
        assertEquals(8, plan.start.y, 0);
        assertEquals(90, plan.start.heading, 0);

        assertEquals(1, plan.paths.size());
        PathSpec path = plan.paths.get("path-1");
        assertEquals(56, path.from.x, 0);
        assertEquals(8, path.from.y, 0);
        assertEquals(61.9295, path.to.x, 0);
        assertEquals(111.4667, path.to.y, 0);
        double[][] control = {{50.4479, 59.6892}, {104.312, 11.7089}, {126.6403, 7.4234},
                {118.9658, 118.6532}, {110.5462, 110.7762}};
        assertEquals(control.length, path.curve.size());
        for (int i = 0; i < control.length; i++) {
            assertEquals(control[i][0], path.curve.get(i).x, 0);
            assertEquals(control[i][1], path.curve.get(i).y, 0);
        }
        assertEquals(HeadingSpec.Kind.LINEAR, path.heading.kind);
        assertEquals(90, path.heading.from, 0);
        assertEquals(90, path.heading.to, 0);

        assertEquals(1, plan.root.children.size());
        assertEquals(Step.Kind.FOLLOW, plan.root.children.get(0).kind);
        assertEquals("path-1", plan.root.children.get(0).args.get("path"));
    }

    @Test
    public void groupsThroughCurvesPiecewiseHeadingsAndWaits() {
        VisualizerConverter.Result result = VisualizerConverter.convert(FEATURES, "features.pp", null);
        Plan plan = read(result.yaml);
        assertEquals("features", plan.name);
        assertEquals("[drive-out, sweep, path-3, curve-through]", plan.paths.keySet().toString());

        PathSpec sweep = plan.paths.get("sweep");
        assertTrue(sweep.isCompound());
        assertEquals(2, sweep.segments.size());
        assertEquals(HeadingSpec.Kind.LINEAR, sweep.heading.kind);
        assertEquals(36, sweep.from.x, 0);
        assertNull(sweep.segments.get(1).from);
        assertTrue(sweep.segments.get(1).heading.reverse);
        assertEquals(84, sweep.to.x, 0);

        PathSpec third = plan.paths.get("path-3");
        assertEquals(HeadingSpec.Kind.PIECEWISE, third.heading.kind);
        assertEquals(3, third.heading.pieces.size());
        assertEquals(0.4, third.heading.pieces.get(0).until, 0);
        assertEquals(HeadingSpec.Kind.FACING, third.heading.pieces.get(1).heading.kind);
        assertEquals(132, third.heading.pieces.get(1).heading.target.x, 0);
        // The last piece continues from the facing-point piece. The Visualizer's own export says 67.8596.
        assertEquals(HeadingSpec.Kind.CONSTANT, third.heading.pieces.get(2).heading.kind);
        assertEquals(67.8596, third.heading.pieces.get(2).heading.from, 0.01);
        assertEquals(1, third.heading.pieces.get(2).until, 0);

        PathSpec through = plan.paths.get("curve-through");
        assertEquals(2, through.through.size());
        assertTrue(through.curve.isEmpty());

        // drive-out, its 0.75 s wait, the 1 s "Spin up" wait, then the other three paths
        StringBuilder steps = new StringBuilder();
        for (Step s : plan.root.children) {
            steps.append(s.command).append(s.kind == Step.Kind.WAIT ? "=" + s.number("seconds") : "").append(' ');
        }
        assertEquals("follow wait=0.75 wait=1.0 follow follow follow ", steps.toString());
    }

    @Test
    public void mergeReplacesPathsAndKeepsEveryOtherLine() {
        String original = VisualizerConverter.convert(SAMPLE, "path.pp.json", "Blue Near").yaml;
        String mySteps = "steps:\n"
                + "  # my own comment\n"
                + "  - follow: path-1\n"
                + "    id: drive\n"
                + "  - wait: 2s   # let it settle\n";
        String edited = original.substring(0, original.indexOf("\nsteps:") + 1) + mySteps;

        String movedEnd = SAMPLE.replace("\"x\": 61.92952380952379", "\"x\": 70.5");
        assertNotEquals(SAMPLE, movedEnd);
        VisualizerConverter.Result merged = VisualizerConverter.merge(edited, movedEnd, "path.pp.json");

        assertTrue(merged.changed);
        assertTrue(merged.yaml.endsWith(mySteps));
        assertTrue(merged.yaml.contains("auto: Blue Near"));
        assertEquals(70.5, read(merged.yaml).paths.get("path-1").to.x, 0);
        assertEquals(1, count(merged.yaml, "# ---- paths:"));
        assertEquals(1, count(merged.yaml, "\npaths:"));
        assertEquals(1, count(merged.yaml, "\nstart:"));

        // The same drawing again changes nothing at all.
        VisualizerConverter.Result again = VisualizerConverter.merge(merged.yaml, movedEnd, "path.pp.json");
        assertFalse(again.changed);
        assertEquals(merged.yaml, again.yaml);
    }

    @Test
    public void mergeIntoAScriptWrittenByHand() {
        String byHand = "jitbrain: 1\n"
                + "auto: Mine\n"
                + "start: {x: 0, y: 0, heading: 0}\n"
                + "\n"
                + "# what the robot does\n"
                + "steps:\n"
                + "  - follow: path-1\n";
        VisualizerConverter.Result merged = VisualizerConverter.merge(byHand, SAMPLE, null);
        Plan plan = read(merged.yaml);
        assertEquals("Mine", plan.name);
        assertEquals(56, plan.start.x, 0);
        assertEquals(1, plan.paths.size());
        assertTrue(merged.yaml.endsWith("# what the robot does\nsteps:\n  - follow: path-1\n"));
    }

    @Test
    public void windowsLineEndingsAreKept() {
        String original = VisualizerConverter.convert(SAMPLE, null, "A").yaml.replace("\n", "\r\n");
        String moved = SAMPLE.replace("\"x\": 61.92952380952379", "\"x\": 70.5");
        String merged = VisualizerConverter.merge(original, moved, null).yaml;
        assertEquals(count(merged, "\n"), count(merged, "\r\n"));
        assertEquals(70.5, read(merged).paths.get("path-1").to.x, 0);
    }

    @Test
    public void namesBecomeValidAndUnique() {
        String two = "{\"version\":\"2.0.0\",\"startPoint\":{\"x\":0,\"y\":0,\"headingDeg\":0},\"lines\":["
                + line("Score!") + "," + line("score") + "," + line("") + "," + line("2nd") + "," + line("follow") + "]}";
        Plan plan = read(VisualizerConverter.convert(two, null, "X").yaml);
        assertEquals("[score, score-2, path-3, path-2nd, follow-2]", plan.paths.keySet().toString());
    }

    private static String line(String name) {
        return "{\"name\":\"" + name + "\",\"kind\":\"atomic\",\"endPoint\":{\"x\":10,\"y\":10},\"controlPoints\":[],"
                + "\"heading\":{\"type\":\"tangential\",\"reverse\":false}}";
    }

    @Test
    public void otherFilesAreRefusedWithAPlainMessage() {
        for (String bad : new String[]{"hello", "[1, 2]", "{\"lines\": 3}"}) {
            try {
                VisualizerConverter.convert(bad, null, null);
                fail("accepted: " + bad);
            } catch (IllegalArgumentException e) {
                assertTrue(e.getMessage(), e.getMessage().startsWith("this is not a Pedro Pathing Visualizer file"));
            }
        }
    }

    private static int count(String text, String what) {
        int n = 0;
        for (int i = text.indexOf(what); i >= 0; i = text.indexOf(what, i + 1)) n++;
        return n;
    }
}
