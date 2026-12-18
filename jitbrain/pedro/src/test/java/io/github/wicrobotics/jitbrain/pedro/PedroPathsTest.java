package io.github.wicrobotics.jitbrain.pedro;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.pedropathing.api.Paths;
import com.pedropathing.api.PoseFactory;
import com.pedropathing.paths.Path;

import org.junit.Test;

import io.github.wicrobotics.jitbrain.TestFiles;
import io.github.wicrobotics.jitbrain.convert.VisualizerConverter;
import io.github.wicrobotics.jitbrain.geometry.PathGeometry;
import io.github.wicrobotics.jitbrain.geometry.Pose;
import io.github.wicrobotics.jitbrain.lang.ScriptReader;
import io.github.wicrobotics.jitbrain.plan.PathSpec;
import io.github.wicrobotics.jitbrain.plan.Plan;

public class PedroPathsTest {
    private static Plan planFrom(String drawing) {
        String yaml = VisualizerConverter.convert(TestFiles.read(drawing), drawing, null).yaml;
        return ScriptReader.read(yaml, "auto.yaml", null);
    }

    /** JIT Brain angles are any number of degrees; Pedro's are radians from -pi to pi. */
    private static double turn(double degrees, double radians) {
        return Pose.turn(degrees, Math.toDegrees(radians));
    }

    @Test
    public void theTeamsOwnPathComesOutAsTheirHandWrittenCode() {
        Plan plan = planFrom("blue-sample.pp.json");
        Path built = PedroPaths.path(PathGeometry.of(plan.paths.get("path-1"), plan.start.point()));

        // AutoPathMerc.path1(), as the Visualizer exported it
        PoseFactory f = PoseFactory.degrees();
        Path written = Paths.curve(f.of(56, 8, 90), f.of(50.4479, 59.6892, 0), f.of(104.312, 11.7089, 0),
                f.of(126.6403, 7.4234, 0), f.of(118.9658, 118.6532, 0), f.of(110.5462, 110.7762, 0),
                f.of(61.9295, 111.4667, 90)).linear(f.of(56, 8, 90), f.of(61.9295, 111.4667, 90));

        for (int i = 0; i <= 20; i++) {
            double t = i / 20.0;
            assertEquals(written.get(t).x(), built.get(t).x(), 1e-9);
            assertEquals(written.get(t).y(), built.get(t).y(), 1e-9);
            assertEquals(written.get(t).heading(), built.get(t).heading(), 1e-9);
        }
    }

    @Test
    public void everyKindOfPathAgreesWithJitBrainsOwnGeometry() {
        Plan plan = planFrom("visualizer-features.pp.json");
        io.github.wicrobotics.jitbrain.geometry.Point at = plan.start.point();
        assertTrue(plan.paths.size() >= 4);
        for (PathSpec spec : plan.paths.values()) {
            PathGeometry geometry = PathGeometry.of(spec, at);
            Path path = PedroPaths.path(geometry);
            String name = spec.name;

            assertEquals(name, geometry.end().x, path.endPose().x(), 1e-6);
            assertEquals(name, geometry.end().y, path.endPose().y(), 1e-6);
            assertEquals(name, geometry.start().x, path.get(0).x(), 1e-6);
            assertEquals(name, geometry.start().y, path.get(0).y(), 1e-6);
            assertEquals(name + " start heading", 0, turn(geometry.headingAt(0), path.get(0).heading()), 0.5);
            assertEquals(name + " end heading", 0, turn(geometry.headingAt(1), path.endPose().heading()), 0.5);

            // Same shape all the way along, including curves through points and compound paths.
            assertEquals(name + " length", geometry.length(), path.curve.length(), 0.002 * geometry.length());
            for (int i = 1; i < 10; i++) {
                double progress = i / 10.0;
                com.pedropathing.math.Vector2D there = path.curve.get(path.curve.parameter(progress));
                assertEquals(name + " x at " + progress, geometry.pointAt(progress).x, there.x(), 0.15);
                assertEquals(name + " y at " + progress, geometry.pointAt(progress).y, there.y(), 0.15);
            }
            at = geometry.end();
        }
    }

    @Test
    public void posesConvertBothWays() {
        com.pedropathing.math.Pose pedro = PedroPaths.toPedro(new Pose(10, 20, 90));
        assertEquals(Math.PI / 2, pedro.heading(), 1e-12);
        Pose back = PedroPaths.fromPedro(pedro);
        assertEquals(10, back.x, 0);
        assertEquals(20, back.y, 0);
        assertEquals(90, back.heading, 1e-9);
    }
}
