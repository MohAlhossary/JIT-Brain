package io.github.wicrobotics.jitbrain.routine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import static io.github.wicrobotics.jitbrain.routine.Routine.at;
import static io.github.wicrobotics.jitbrain.routine.Routine.points;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import example.Drive;
import example.Midbrain;
import example.Shooter;
import io.github.wicrobotics.jitbrain.TestFiles;
import io.github.wicrobotics.jitbrain.geometry.Pose;
import io.github.wicrobotics.jitbrain.lang.ScriptReader;
import io.github.wicrobotics.jitbrain.mapping.DeviceDef;
import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.mapping.MappingReader;
import io.github.wicrobotics.jitbrain.plan.HeadingSpec;
import io.github.wicrobotics.jitbrain.plan.Plan;
import io.github.wicrobotics.jitbrain.plan.Step;
import io.github.wicrobotics.jitbrain.runtime.Clock;
import io.github.wicrobotics.jitbrain.runtime.DeviceRegistry;
import io.github.wicrobotics.jitbrain.runtime.PlanRun;

/** A routine written in Java must run exactly like the script it mirrors. */
public class RoutineTest {
    private double now;
    private final Clock clock = new Clock() {
        @Override
        public double seconds() {
            return now;
        }
    };
    private final List<String> log = new ArrayList<>();
    private final PlanRun.Log logger = new PlanRun.Log() {
        @Override
        public void message(String text) {
            log.add(text);
        }
    };

    @Before
    public void reset() {
        Shooter.spinUpSeconds = 1.0;
        Midbrain.secondsPerShot = 0.5;
    }

    private void play(PlanRun run) {
        now = 0;
        run.begin();
        for (int tick = 1; !run.isOver() && tick < 5000; tick++) {
            run.tick();
            now = tick * 0.02 + 1e-6;
        }
        assertTrue(run.report().toString(), run.isOver());
    }

    @Test
    public void theExampleWrittenInJavaRunsLikeTheScript() {
        // ---- the script ----
        Mapping mapping = MappingReader.read(TestFiles.read("mapping.xml"), "mapping.xml");
        Plan plan = ScriptReader.read(TestFiles.read("example.yaml"), "example.yaml", mapping);
        final double[] scriptLight = {-1};
        DeviceRegistry robot = new DeviceRegistry(mapping, Collections.<Object>singletonList(clock), new DeviceRegistry.Hardware() {
            @Override
            public Object get(DeviceDef def) {
                return new Object() {
                    @SuppressWarnings("unused")
                    public void setPosition(double position) {
                        scriptLight[0] = position;
                    }
                };
            }
        }, getClass().getClassLoader());
        robot.drive().setStartPose(plan.start);
        PlanRun script = new PlanRun(plan, robot, clock, logger);
        play(script);

        // ---- the same thing in Java ----
        final Drive drive = new Drive(clock);
        final Shooter shooter = new Shooter(clock);
        final Midbrain midbrain = new Midbrain(clock, shooter);
        final double[] light = {-1};

        Routine routine = new Routine("Blue Near", new Pose(56, 8, 90));
        routine.path("path-1", at(56, 8), at(61.9295, 111.4667),
                points(50.4479, 59.6892, 104.312, 11.7089, 126.6403, 7.4234, 118.9658, 118.6532, 110.5462, 110.7762),
                null, HeadingSpec.linear(90, 90, false));

        Routine.Item driveStep = routine.follow("path-1").id("drive");
        Routine.Item spin = routine.command("spin-up", "shooter").id("spin")
                .does(() -> shooter.spinTo(2500.0)).doneWhen(() -> shooter.atSpeed()).cancel(() -> shooter.idle());
        Routine.Item lightStep = routine.command("light", "rgb").does(() -> light[0] = 0.611);
        Routine.Item shoot = routine.command("shoot-pollen", "midbrain")
                .does(() -> midbrain.shootPollen(2)).cancel(() -> midbrain.stopShooting());
        Routine.Item park = routine.goTo(56.0, 30.0, 90.0);

        spin.startWith(driveStep, 0.5);
        lightStep.atPath("path-1", 0.8);
        shoot.startAfter(driveStep).startAfter(spin).onlyWhen(() -> shooter.atSpeed()).waitAtMost(2.0).runIfLate().runAtMost(3.0);
        park.atTime(20.0);

        PlanRun java = routine.build(drive, clock, logger);
        play(java);

        assertEquals(plan.steps.size(), routine.plan().steps.size());
        for (Step step : plan.steps) {
            Step other = routine.plan().steps.get(step.index);
            assertEquals(step.command, other.command);
            assertEquals(step.toString(), script.status(step), java.status(other));
            assertEquals(step.toString(), script.startedAt(step), java.startedAt(other), 1e-9);
            assertEquals(step.toString(), script.finishedAt(step), java.finishedAt(other), 1e-9);
        }
        assertEquals(2, midbrain.shots);
        assertEquals(scriptLight[0], light[0], 0);
        assertEquals(56, drive.pose().x, 0.01);
        assertEquals(30, drive.pose().y, 0.01);
        assertTrue(log.toString(), log.isEmpty());
    }

    @Test
    public void blocksLimitsAndTakingOver() {
        final Drive drive = new Drive(clock);
        final Shooter shooter = new Shooter(clock);
        final Midbrain midbrain = new Midbrain(clock, shooter);

        Routine routine = new Routine("Blocks", new Pose(0, 0, 0));
        routine.path("long", null, at(80, 0), null, null, HeadingSpec.constant(0));

        Routine.Item both = routine.together().id("both");
        Routine.Item out = routine.follow("long");                       // 2 s
        routine.inOrder();
        routine.waitFor(0.5);
        Routine.Item shots = routine.command("shoot-pollen", "midbrain")  // 10 shots would take 5 s
                .does(() -> midbrain.shootPollen(10)).cancel(() -> midbrain.stopShooting());
        routine.end();
        routine.end();
        Routine.Item never = routine.command("drop-pollen", "midbrain").does(() -> midbrain.dropPollen());
        Routine.Item turn = routine.rotateBy(90.0);
        routine.log("done");

        both.runAtMost(1.7);
        never.onlyWhen(() -> false).waitAtMost(1.0);

        PlanRun run = routine.build(drive, clock, logger);
        play(run);

        assertEquals(PlanRun.Status.CUT_SHORT, run.status(both.step));
        assertEquals(1.7, run.finishedAt(both.step), 0.03);
        assertEquals(PlanRun.Status.CUT_SHORT, run.status(out.step));
        assertEquals(PlanRun.Status.CUT_SHORT, run.status(shots.step));
        assertEquals(2, midbrain.shots);                                  // at 1.0 s and 1.5 s
        assertTrue(midbrain.stoppedShooting);
        assertEquals(PlanRun.Status.SKIPPED, run.status(never.step));
        assertEquals(2.7, run.finishedAt(never.step), 0.03);
        assertEquals(0, midbrain.drops);
        assertEquals(PlanRun.Status.DONE, run.status(turn.step));
        // the path was cut short, so the turn counts from where the robot really is
        assertEquals(68, drive.pose().x, 1.5);
        assertEquals(90, drive.pose().heading, 0.01);
        assertEquals("done", log.get(log.size() - 1));
    }

    @Test
    public void aRoutineAsOneAction() {
        final Shooter shooter = new Shooter(clock);
        final Midbrain midbrain = new Midbrain(clock, shooter);
        Routine routine = new Routine("feed", null);
        routine.command("spin", "shooter").does(() -> shooter.spinTo(2500.0)).doneWhen(() -> shooter.atSpeed());   // 1 s
        routine.command("shoot", "midbrain").does(() -> midbrain.shootPollen(4)).cancel(() -> midbrain.stopShooting());   // 2 s

        io.github.wicrobotics.jitbrain.runtime.Action action = routine.action(clock, logger);
        int loops = 0;
        for (now = 0; !action.isDone(); now = ++loops * 0.02 + 1e-6) assertTrue(loops < 500);
        assertEquals(3.0, now, 0.05);
        assertEquals(4, midbrain.shots);

        // the same again, stopped half way through the shots
        midbrain.shots = 0;
        Routine again = new Routine("feed", null);
        again.command("shoot", "midbrain").does(() -> midbrain.shootPollen(4)).cancel(() -> midbrain.stopShooting());
        now = 10;
        action = again.action(clock, logger);
        for (loops = 0; now < 11.1; now = 10 + ++loops * 0.02 + 1e-6) assertFalse(action.isDone());
        action.cancel();
        assertTrue(action.isDone());
        assertTrue(midbrain.stoppedShooting);
        assertEquals(2, midbrain.shots);
    }

    @Test
    public void mistakesInTheJavaAreCaughtEarly() {
        Routine routine = new Routine("x", new Pose(0, 0, 0));
        try {
            routine.follow("nowhere");
            fail();
        } catch (IllegalArgumentException e) {
            assertEquals("there is no path called \"nowhere\"", e.getMessage());
        }
        routine.together();
        try {
            routine.build(null, clock, null);
            fail();
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("was not ended with end()"));
        }
        routine.end();
        routine.command("forgot", null);
        PlanRun run = routine.build(null, clock, logger);
        play(run);
        assertEquals("[Step forgot failed: the command \"forgot\" has no does(...)]", log.toString());
    }
}
