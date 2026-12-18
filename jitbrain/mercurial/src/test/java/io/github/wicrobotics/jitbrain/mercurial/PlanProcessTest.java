package io.github.wicrobotics.jitbrain.mercurial;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import static dev.frozenmilk.dairy.mercurial.continuations.Continuations.exec;
import static dev.frozenmilk.dairy.mercurial.continuations.Continuations.sequence;
import static dev.frozenmilk.dairy.mercurial.continuations.Continuations.waitUntil;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.frozenmilk.dairy.mercurial.Mercurial;
import dev.frozenmilk.dairy.mercurial.continuations.Continuation;
import example.Midbrain;
import example.Shooter;
import io.github.wicrobotics.jitbrain.TestFiles;
import io.github.wicrobotics.jitbrain.lang.ScriptReader;
import io.github.wicrobotics.jitbrain.mapping.DeviceDef;
import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.mapping.MappingReader;
import io.github.wicrobotics.jitbrain.plan.Plan;
import io.github.wicrobotics.jitbrain.plan.Step;
import io.github.wicrobotics.jitbrain.runtime.Clock;
import io.github.wicrobotics.jitbrain.runtime.DeviceRegistry;
import io.github.wicrobotics.jitbrain.runtime.PlanRun;
import io.github.wicrobotics.jitbrain.runtime.PlanRun.Status;

/**
 * Runs scripts through the real Mercurial scheduler, on the desktop, with a simulated robot and a
 * fake clock. {@link PlanProcess} is the process {@link MercurialBackend} starts on the robot.
 */
public class PlanProcessTest {
    private static final double TICK = 0.02;

    public static final class Servo {
        public double position = -1;

        public void setPosition(double position) {
            this.position = position;
        }
    }

    /** A device whose commands are written with Mercurial. */
    public static final class Gate {
        public final List<String> events = new ArrayList<>();
        public boolean sensor;

        /** Open, wait for the sensor, close: a Mercurial sequence returned to JIT Brain. */
        public Continuation.Builder<?> cycle() {
            return sequence(
                    exec(() -> events.add("open")),
                    waitUntil(() -> sensor),
                    exec(() -> events.add("close")));
        }

        public Continuation.Builder<?> broken() {
            return sequence(exec(() -> events.add("before")), exec(() -> {
                throw new IllegalStateException("gate stuck");
            }));
        }

        public void release() {
            events.add("release");
        }
    }

    private static final String GATE_MAPPING = "<jitbrain version=\"1\">\n"
            + "<device id=\"gate\" class=\"io.github.wicrobotics.jitbrain.mercurial.PlanProcessTest$Gate\"/>\n"
            + "<command name=\"cycle\" device=\"gate\" method=\"cycle\" cancel=\"release\"/>\n"
            + "<command name=\"broken\" device=\"gate\" method=\"broken\"/>\n"
            + "</jitbrain>";

    private double now = 50;
    private int ticks;
    private final List<String> log = new ArrayList<>();
    private final Clock clock = new Clock() {
        @Override
        public double seconds() {
            return now;
        }
    };
    private Plan plan;
    private DeviceRegistry robot;
    private PlanRun run;

    @Before
    public void freshScheduler() {
        Mercurial.initialiseThread();
        Shooter.spinUpSeconds = 1.0;
        Midbrain.secondsPerShot = 0.5;
    }

    private void load(String yaml, String mappingXml) {
        Mapping mapping = MappingReader.read(mappingXml, "mapping.xml");
        plan = ScriptReader.read(yaml, "auto.yaml", mapping);
        robot = new DeviceRegistry(mapping, Collections.<Object>singletonList(clock), new DeviceRegistry.Hardware() {
            @Override
            public Object get(DeviceDef def) {
                return new Servo();
            }
        }, getClass().getClassLoader()).with(new ContinuationAdapter());
        run = new PlanRun(plan, robot, clock, new PlanRun.Log() {
            @Override
            public void message(String text) {
                log.add(text);
            }
        });
        if (robot.drive() != null) robot.drive().setStartPose(plan.start);
    }

    /** One loop of the OpMode: poll every fiber, then let 20 ms pass. */
    private void loop() {
        Mercurial.scheduler().poll();
        now = 50 + ++ticks * TICK + 1e-6;
    }

    private void playUntilOver() {
        for (int i = 0; i < 3000 && !run.isOver(); i++) loop();
        assertTrue("the script did not end:\n" + run.report(), run.isOver());
    }

    @Test
    public void mercurialRunsTheExampleExactlyAsThePlainLoopDoes() {
        String script = TestFiles.read("example.yaml");

        // the reference: the same script ticked from a plain loop
        load(script, TestFiles.read("mapping.xml"));
        PlanRun ticked = run;
        Plan tickedPlan = plan;
        ticked.begin();
        while (!ticked.isOver()) {
            ticked.tick();
            now = 50 + ++ticks * TICK + 1e-6;
        }

        // through Mercurial: nothing may start before PLAY
        now = 50;
        ticks = 0;
        load(script, TestFiles.read("mapping.xml"));
        final boolean[] play = {false};
        new PlanProcess(run, () -> play[0], null);
        Mercurial.scheduler().poll();
        Mercurial.scheduler().poll();
        assertFalse(run.hasBegun());
        assertEquals(Status.WAITING, run.status(plan.step("drive")));

        play[0] = true;
        playUntilOver();

        for (Step step : plan.steps) {
            Step reference = tickedPlan.steps.get(step.index);
            assertEquals(step.toString(), ticked.status(reference), run.status(step));
            // Mercurial polls the process on every loop, so no time is more than one loop out
            assertEquals(step.toString(), ticked.startedAt(reference), run.startedAt(step), TICK + 1e-5);
            assertEquals(step.toString(), ticked.finishedAt(reference), run.finishedAt(step), TICK + 1e-5);
        }
        assertEquals(2, ((Midbrain) robot.device("midbrain")).shots);
        assertTrue(log.toString(), log.isEmpty());
    }

    private static final String HEAD = "jitbrain: 1\nstart: {x: 0, y: 0, heading: 0}\nsteps:\n";

    @Test
    public void aCommandCanBeAMercurialSequence() {
        load(HEAD + "  - cycle\n  - log: closed\n", GATE_MAPPING);
        Gate gate = (Gate) robot.device("gate");
        new PlanProcess(run, () -> true, null);
        for (int i = 0; i < 50; i++) loop();
        assertEquals("[open]", gate.events.toString());
        assertEquals(Status.RUNNING, run.status(plan.root.children.get(0)));
        assertEquals(Status.WAITING, run.status(plan.root.children.get(1)));

        gate.sensor = true;
        playUntilOver();
        assertEquals("[open, close]", gate.events.toString());
        assertEquals(Status.DONE, run.status(plan.root.children.get(0)));
        assertEquals("[closed]", log.toString());
    }

    @Test
    public void runAtMostInterruptsTheSequence() {
        load(HEAD + "  - cycle:\n    run-at-most: 1s\n  - log: next\n", GATE_MAPPING);
        Gate gate = (Gate) robot.device("gate");
        new PlanProcess(run, () -> true, null);
        playUntilOver();
        assertEquals(Status.CUT_SHORT, run.status(plan.root.children.get(0)));
        assertEquals(1.0, run.finishedAt(plan.root.children.get(0)), TICK + 1e-5);
        // the sequence was stopped before "close", and the cancel method ran
        assertEquals("[open, release]", gate.events.toString());

        // the interrupted fiber really is gone: the sensor no longer closes the gate
        gate.sensor = true;
        for (int i = 0; i < 10; i++) loop();
        assertEquals("[open, release]", gate.events.toString());
    }

    @Test
    public void aSequenceThatThrowsFailsItsStepAndTheScriptCarriesOn() {
        load(HEAD + "  - broken\n  - log: carried on\n", GATE_MAPPING);
        new PlanProcess(run, () -> true, null);
        playUntilOver();
        assertEquals(Status.FAILED, run.status(plan.root.children.get(0)));
        assertEquals(2, log.size());
        assertTrue(log.get(0), log.get(0).startsWith("Step broken on line 4 failed: "));
        assertTrue(log.get(0), log.get(0).contains("gate stuck"));
        assertEquals("carried on", log.get(1));
    }
}
