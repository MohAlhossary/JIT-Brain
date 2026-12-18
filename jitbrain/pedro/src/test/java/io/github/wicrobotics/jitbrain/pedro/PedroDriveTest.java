package io.github.wicrobotics.jitbrain.pedro;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.pedropathing.algorithm.Algorithm;
import com.pedropathing.drivetrain.DrivePowers;
import com.pedropathing.drivetrain.Drivetrain;
import com.pedropathing.follower.Follower;
import com.pedropathing.localization.Localizer;
import com.pedropathing.localization.MotionState;
import com.pedropathing.math.Twist;
import com.pedropathing.math.Vector2D;
import com.pedropathing.paths.PathTracker;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import io.github.wicrobotics.jitbrain.geometry.PathGeometry;
import io.github.wicrobotics.jitbrain.geometry.Point;
import io.github.wicrobotics.jitbrain.geometry.Pose;
import io.github.wicrobotics.jitbrain.plan.HeadingSpec;
import io.github.wicrobotics.jitbrain.routine.Routine;
import io.github.wicrobotics.jitbrain.runtime.Clock;
import io.github.wicrobotics.jitbrain.runtime.LoopBackend;
import io.github.wicrobotics.jitbrain.runtime.PlanRun;

/**
 * {@link PedroDrive} on a real Pedro {@link Follower}. The follower's three parts are pretend: a
 * localizer that is told where the robot is, a drivetrain that writes down its orders, and a
 * following algorithm that moves the robot along the path at a fixed pace.
 */
public class PedroDriveTest {
    private com.pedropathing.math.Pose where = new com.pedropathing.math.Pose(0, 0, 0);
    private final List<String> orders = new ArrayList<>();
    /** Path completion gained per update while following. */
    private double pace = 0.1;
    private double completion;
    private PathTracker tracking;

    private final Localizer localizer = new Localizer() {
        @Override
        public void setPose(com.pedropathing.math.Pose pose) {
            where = pose;
        }

        @Override
        public MotionState state() {
            return MotionState.ofTwist(where, Twist.zero());
        }

        @Override
        public void update() {
        }

        @Override
        public void reset() {
        }
    };

    private final Drivetrain drivetrain = new Drivetrain() {
        @Override
        public void drive(DrivePowers powers, boolean compensate) {
            if (orders.isEmpty() || !orders.get(orders.size() - 1).equals("drive")) orders.add("drive");
        }

        @Override
        public double maxScaling(DrivePowers a, DrivePowers b) {
            return 1;
        }

        @Override
        public void stop() {
            orders.add("stop");
        }

        @Override
        public void stop(boolean brake) {
            orders.add("stop");
        }

        @Override
        public Map<String, Object> debug() {
            return Collections.emptyMap();
        }

        @Override
        public double interpolateVelocity(double a, double b, double c) {
            return 0;
        }
    };

    private final Algorithm algorithm = new Algorithm() {
        @Override
        public DrivePowers calculatePath(Drivetrain d, PathTracker tracker, MotionState state, double dt) {
            if (tracking != tracker) {
                tracking = tracker;
                completion = 0;
            }
            completion = Math.min(1, completion + pace);
            where = tracker.path().get(tracker.path().curve.parameter(completion));
            if (completion >= 1) tracker.advance();   // as a real algorithm does at the end of a path
            return new DrivePowers(0.5, 0, 0);
        }

        @Override
        public DrivePowers calculateHold(Drivetrain d, com.pedropathing.math.Pose pose, MotionState state, boolean b, double dt) {
            orders.add(String.format(java.util.Locale.US, "hold %.0f %.0f %.0f", pose.x(), pose.y(), Math.toDegrees(pose.heading())));
            return DrivePowers.zero();
        }

        @Override
        public double completion() {
            return completion;
        }

        @Override
        public com.pedropathing.math.Pose closestPose() {
            return where;
        }

        @Override
        public Vector2D closestTangent() {
            return Vector2D.cartesian(1, 0);
        }

        @Override
        public Vector2D closestNormal() {
            return Vector2D.cartesian(0, 1);
        }

        @Override
        public double curvature() {
            return 0;
        }

        @Override
        public double remainingDistance() {
            return 0;
        }

        @Override
        public boolean atParametricEnd() {
            return completion >= 1;
        }

        @Override
        public void reset() {
        }

        @Override
        public boolean isBusy() {
            return completion < 1;
        }

        @Override
        public Map<String, Object> debug() {
            return Collections.emptyMap();
        }
    };

    private static PathGeometry line(double fromX, double fromY, double toX, double toY) {
        Routine routine = new Routine("x", new Pose(fromX, fromY, 0));
        routine.path("p", new Point(fromX, fromY), new Point(toX, toY), null, null, HeadingSpec.constant(90));
        return PathGeometry.of(routine.plan().paths.get("p"), new Point(fromX, fromY));
    }

    @Test
    public void followsThenHoldsTheEnd() {
        PedroDrive drive = new PedroDrive(new Follower(localizer, drivetrain, algorithm));
        drive.setStartPose(new Pose(10, 20, 90));
        assertEquals(10, drive.pose().x, 1e-9);
        assertEquals(20, drive.pose().y, 1e-9);
        assertEquals(90, drive.pose().heading, 1e-9);
        assertFalse(drive.isBusy());
        assertEquals(1, drive.progress(), 0);

        drive.follow(line(10, 20, 10, 60), true);
        assertTrue(drive.isBusy());
        double last = 0;
        int updates = 0;
        while (drive.isBusy()) {
            drive.update();
            assertTrue(drive.progress() >= last);
            last = drive.progress();
            assertTrue(++updates < 50);
        }
        assertEquals(10, updates, 2);
        assertEquals(60, drive.pose().y, 0.01);
        assertEquals(1, drive.progress(), 0);

        // the step asked to hold the end: later updates keep holding that pose
        orders.clear();
        drive.update();
        drive.update();
        assertTrue(orders.toString(), orders.contains("hold 10 60 90"));
        assertFalse(orders.toString(), orders.contains("stop"));
    }

    @Test
    public void withoutHoldEndTheRobotLetsGo() {
        PedroDrive drive = new PedroDrive(new Follower(localizer, drivetrain, algorithm));
        drive.setStartPose(new Pose(0, 0, 90));
        drive.follow(line(0, 0, 30, 0), false);
        for (int i = 0; i < 20; i++) drive.update();
        assertFalse(drive.isBusy());
        orders.clear();
        drive.update();
        drive.update();
        assertFalse(orders.toString(), orders.toString().contains("hold"));

        drive.hold(new Pose(5, 6, 180));
        drive.update();
        assertTrue(orders.toString(), orders.contains("hold 5 6 180"));
        drive.stop();
        assertEquals("stop", orders.get(orders.size() - 1));
    }

    /** A whole routine on the plain loop: the drive is updated by the loop, the steps wait for it. */
    @Test
    public void aRoutineOnThePlainLoop() {
        final PedroDrive drive = new PedroDrive(new Follower(localizer, drivetrain, algorithm));
        final double[] now = {0};
        Clock clock = new Clock() {
            @Override
            public double seconds() {
                return now[0];
            }
        };
        pace = 0.02;   // 50 updates per path
        Routine routine = new Routine("there and back", new Pose(0, 0, 0));
        routine.path("out", null, new Point(40, 0), null, null, HeadingSpec.constant(0));
        Routine.Item out = routine.follow("out");
        Routine.Item half = routine.log("half way").atPath("out", 0.5);
        Routine.Item back = routine.goTo(0.0, 0.0, 0.0).startAfter(out);
        final List<String> log = new ArrayList<>();
        final PlanRun run = routine.build(drive, clock, new PlanRun.Log() {
            @Override
            public void message(String text) {
                log.add(text + " at x=" + Math.round(drive.pose().x));
            }
        });
        LoopBackend.run(run, Collections.singletonList(drive), new LoopBackend.Host() {
            @Override
            public boolean waitForStart() {
                return true;
            }

            @Override
            public boolean isActive() {
                return now[0] < 5;
            }

            @Override
            public void loop(PlanRun r) {
                now[0] += 0.02;
            }
        });
        assertEquals("[half way at x=20]", log.toString());
        assertEquals(PlanRun.Status.DONE, run.status(out.step()));
        assertEquals(PlanRun.Status.DONE, run.status(half.step()));
        assertEquals(PlanRun.Status.DONE, run.status(back.step()));
        assertEquals(1.0, run.finishedAt(out.step()), 0.1);
        assertEquals(2.0, run.finishedAt(back.step()), 0.1);
        assertEquals(0, drive.pose().x, 0.01);
    }
}
