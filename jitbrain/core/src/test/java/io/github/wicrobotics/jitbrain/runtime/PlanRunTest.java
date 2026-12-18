package io.github.wicrobotics.jitbrain.runtime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import example.Drive;
import example.Midbrain;
import example.Shooter;
import io.github.wicrobotics.jitbrain.TestFiles;
import io.github.wicrobotics.jitbrain.geometry.PathGeometry;
import io.github.wicrobotics.jitbrain.lang.ScriptReader;
import io.github.wicrobotics.jitbrain.mapping.DeviceDef;
import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.mapping.MappingReader;
import io.github.wicrobotics.jitbrain.plan.Plan;
import io.github.wicrobotics.jitbrain.plan.Step;
import io.github.wicrobotics.jitbrain.runtime.PlanRun.Status;
import io.github.wicrobotics.jitbrain.util.ScriptError;

/** Runs scripts on a simulated robot with a fake clock and checks what happened, and when. */
public class PlanRunTest {
    private static final double TICK = 0.02;

    /** The robot starts at (0, 0) facing along x. "long" takes 2 s to drive, "short" 0.5 s. */
    private static final String HEAD = "jitbrain: 1\n"
            + "start: {x: 0, y: 0, heading: 0}\n"
            + "paths:\n"
            + "  long: {to: [80, 0], heading: {constant: 0}}\n"
            + "  short: {to: [20, 0], heading: {constant: 0}}\n"
            + "steps:\n";

    public static final class Servo {
        public double position = -1;

        public void setPosition(double position) {
            this.position = position;
        }
    }

    /** A simulated robot running one script. */
    private static final class Sim {
        static final double INIT = 100;   // any moment: only differences matter
        int ticks;
        double now = INIT;
        final List<String> log = new ArrayList<>();
        final Servo servo = new Servo();
        final Plan plan;
        final DeviceRegistry robot;
        final PlanRun run;
        final Clock clock = new Clock() {
            @Override
            public double seconds() {
                return now;
            }
        };

        Sim(String yaml) {
            this(yaml, TestFiles.read("mapping.xml"));
        }

        Sim(String yaml, String mappingXml) {
            Mapping mapping = MappingReader.read(mappingXml, "mapping.xml");
            plan = ScriptReader.read(yaml, "auto.yaml", mapping);
            robot = new DeviceRegistry(mapping, Collections.<Object>singletonList(clock), new DeviceRegistry.Hardware() {
                @Override
                public Object get(DeviceDef def) {
                    return def.config.equals("rgbIndicator") ? servo : null;
                }
            }, PlanRunTest.class.getClassLoader());
            run = new PlanRun(plan, robot, clock, new PlanRun.Log() {
                @Override
                public void message(String text) {
                    log.add(text);
                }
            });
            robot.drive().setStartPose(plan.start);
        }

        /** Runs until the script is over, or for at most the given number of seconds. */
        Sim play(double atMost) {
            run.begin();
            while (!run.isOver() && run.time() < atMost) {
                run.tick();
                tick();
            }
            return this;
        }

        /** A hair past each multiple of the loop time, so that rounding never decides a test. */
        void tick() {
            now = INIT + ++ticks * TICK + 1e-6;
        }

        Sim play() {
            play(60);
            assertTrue("the script did not end:\n" + run.report(), run.isOver());
            return this;
        }

        Step step(int number) {
            return plan.root.children.get(number - 1);
        }

        Drive drive() {
            return (Drive) robot.drive();
        }

        Shooter shooter() {
            return (Shooter) robot.device("shooter");
        }

        Midbrain midbrain() {
            return (Midbrain) robot.device("midbrain");
        }

        void started(Step step, double seconds) {
            assertEquals(step + " started", seconds, run.startedAt(step), TICK * 1.6);
        }

        void finished(Step step, Status how, double seconds) {
            assertEquals(step.toString(), how, run.status(step));
            assertEquals(step + " finished", seconds, run.finishedAt(step), TICK * 1.6);
        }
    }

    @Before
    public void resetSimulation() {
        Shooter.spinUpSeconds = 1.0;
        Midbrain.secondsPerShot = 0.5;
    }

    // ------------------------------------------------------------------ order

    @Test
    public void theExampleFromTheLanguageDefinition() {
        Sim sim = new Sim(TestFiles.read("example.yaml"));
        double driveTime = PathGeometry.of(sim.plan.paths.get("path-1"), sim.plan.start.point()).length() / Drive.SPEED;
        sim.play();

        Step drive = sim.plan.step("drive");
        Step spin = sim.plan.step("spin");
        Step light = sim.step(3);
        Step shoot = sim.step(4);
        Step park = sim.step(5);

        sim.started(drive, 0);
        sim.finished(drive, Status.DONE, driveTime);
        sim.started(spin, 0.5);                           // start-with: drive + 0.5s
        sim.finished(spin, Status.DONE, 1.5);             // done-when: shooter-ready
        sim.started(light, 0.8 * driveTime);              // at-location: 80 % of the path
        assertEquals(0.611, sim.servo.position, 0);
        sim.started(shoot, driveTime);                    // after both, and the shooter is ready
        sim.finished(shoot, Status.DONE, driveTime + 1.0);
        assertEquals(2, sim.midbrain().shots);
        assertFalse(sim.run.wasLate(shoot));
        sim.started(park, 20);                            // at-time: 20s
        assertEquals(Status.DONE, sim.run.status(park));
        assertEquals(56, sim.drive().pose().x, 0.01);
        assertEquals(30, sim.drive().pose().y, 0.01);
        assertEquals(90, sim.drive().pose().heading, 0.01);
        assertTrue(sim.log.toString(), sim.log.isEmpty());
        assertTrue(sim.drive().calls.toString().startsWith("start (56"));
    }

    @Test
    public void stepsRunOneAfterAnotherByDefault() {
        Sim sim = new Sim(HEAD + "  - follow: short\n  - wait: 1s\n  - drop-pollen\n  - log: done\n").play();
        sim.finished(sim.step(1), Status.DONE, 0.5);
        sim.started(sim.step(2), 0.5);
        sim.finished(sim.step(2), Status.DONE, 1.5);
        sim.finished(sim.step(3), Status.DONE, 1.5);
        assertEquals(1, sim.midbrain().drops);
        assertEquals("[done]", sim.log.toString());
    }

    @Test
    public void twoMechanismsAtOnce() {
        Sim sim = new Sim(HEAD + "  - together:\n"
                + "      - follow: long\n"
                + "      - spin-up: 3000\n"
                + "      - light: red\n"
                + "  - drop-pollen\n").play();
        Step both = sim.step(1);
        sim.started(both.children.get(0), 0);
        sim.started(both.children.get(1), 0);
        sim.started(both.children.get(2), 0);
        sim.finished(both.children.get(1), Status.DONE, 1.0);
        sim.finished(both, Status.DONE, 2.0);             // a block ends when everything in it has
        sim.started(sim.step(2), 2.0);
        assertEquals(0.277, sim.servo.position, 0);
        assertEquals(3000, sim.shooter().rpm, 0);
    }

    @Test
    public void startAfterWithADelayAndBefore() {
        Sim sim = new Sim(HEAD + "  - follow: short\n    id: a\n"
                + "  - spin-up: 3000\n    id: spin\n    start-with: a\n    before: c\n"
                + "  - light: blue\n    start-after: a + 0.3s\n"
                + "  - drop-pollen:\n    id: c\n    start-after: a\n").play();
        sim.started(sim.step(3), 0.8);
        sim.started(sim.plan.step("c"), 1.0);             // a ended at 0.5, but spin must end first
    }

    @Test
    public void repeat() {
        Sim sim = new Sim(HEAD + "  - repeat:\n      times: 3\n      steps:\n        - wait: 0.5s\n        - drop-pollen\n").play();
        sim.finished(sim.step(1), Status.DONE, 1.5);
        assertEquals(3, sim.midbrain().drops);
    }

    // ------------------------------------------------------------------ places and conditions

    @Test
    public void atLocation() {
        Sim sim = new Sim(HEAD + "  - follow: long\n"
                + "  - light: blue\n    at-location: {path: long, progress: 0.25}\n"
                + "  - drop-pollen:\n    at-location: {x: 60, y: 0, within: 4}\n").play();
        sim.started(sim.step(2), 0.5);
        sim.started(sim.step(3), 1.4);                    // 56 inches along at 40 inches a second
    }

    @Test
    public void aPlaceOnAPathThatEndedEarlyStillCounts() {
        Sim sim = new Sim(HEAD + "  - follow: long\n    run-at-most: 0.5s\n"
                + "  - light: blue\n    at-location: {path: long, progress: 0.9}\n").play();
        sim.finished(sim.step(1), Status.CUT_SHORT, 0.5);
        sim.started(sim.step(2), 0.5);
        assertEquals(20, sim.drive().pose().x, 1.0);      // the drive holds where it was stopped
        assertTrue(sim.drive().calls.toString(), sim.drive().calls.toString().contains("hold (2"));
    }

    @Test
    public void whenWaitsForACondition() {
        Sim sim = new Sim(HEAD + "  - spin-up: 3000\n    id: spin\n"
                + "  - shoot-pollen:\n    start-with: spin\n    when: [shooter-ready, not jammed]\n").play();
        sim.started(sim.step(2), 1.0);
        sim.finished(sim.step(2), Status.DONE, 1.5);
    }

    // ------------------------------------------------------------------ limits

    @Test
    public void aLateStepIsSkippedByDefault() {
        Sim sim = new Sim(HEAD + "  - shoot-pollen:\n    when: shooter-ready\n    wait-at-most: 2s\n  - drop-pollen\n").play();
        sim.finished(sim.step(1), Status.SKIPPED, 2.0);
        assertEquals(0, sim.midbrain().shots);
        sim.started(sim.step(2), 2.0);                    // the script carries on
        assertEquals("[Step shoot-pollen on line 7 was skipped: still not ready after 2.0 s.]", sim.log.toString());
    }

    @Test
    public void aLateStepRunsAnywayWhenToldTo() {
        Sim sim = new Sim(HEAD + "  - shoot-pollen:\n    when: shooter-ready\n    wait-at-most: 2s\n    if-late: run\n").play();
        sim.started(sim.step(1), 2.0);
        sim.finished(sim.step(1), Status.DONE, 2.5);
        assertTrue(sim.run.wasLate(sim.step(1)));
        assertEquals(1, sim.midbrain().shots);
        assertEquals("[Step shoot-pollen on line 7 waited 2.0 s and is running late.]", sim.log.toString());
    }

    @Test
    public void waitAtMostCountsFromTheStepsTurnNotFromPlay() {
        Sim sim = new Sim(HEAD + "  - wait: 3s\n  - shoot-pollen:\n    when: shooter-ready\n    wait-at-most: 1s\n").play();
        sim.finished(sim.step(2), Status.SKIPPED, 4.0);
    }

    @Test
    public void runAtMostStopsAStepAndCallsItsCancelMethod() {
        Sim sim = new Sim(HEAD + "  - shoot-pollen: {count: 10}\n    run-at-most: 1.2s\n  - drop-pollen\n").play();
        sim.finished(sim.step(1), Status.CUT_SHORT, 1.2);
        assertEquals(2, sim.midbrain().shots);
        assertTrue(sim.midbrain().stoppedShooting);
        sim.started(sim.step(2), 1.2);
    }

    @Test
    public void runAtMostOnABlockStopsWhatRunsAndSkipsTheRest() {
        Sim sim = new Sim(HEAD + "  - together:\n"
                + "      - follow: short\n"
                + "      - in-order:\n"
                + "          - wait: 1s\n"
                + "          - wait: 10s\n"
                + "          - drop-pollen\n"
                + "    run-at-most: 2s\n"
                + "  - log: next\n").play();
        Step block = sim.step(1);
        Step inner = block.children.get(1);
        sim.finished(block, Status.CUT_SHORT, 2.0);
        sim.finished(block.children.get(0), Status.DONE, 0.5);
        sim.finished(inner, Status.CUT_SHORT, 2.0);
        sim.finished(inner.children.get(0), Status.DONE, 1.0);
        sim.finished(inner.children.get(1), Status.CUT_SHORT, 2.0);
        sim.finished(inner.children.get(2), Status.SKIPPED, 2.0);
        assertEquals(0, sim.midbrain().drops);
        sim.started(sim.step(2), 2.0);
    }

    // ------------------------------------------------------------------ one mechanism, one command

    @Test
    public void aNewerCommandTakesOverTheMechanism() {
        Sim sim = new Sim(HEAD + "  - follow: long\n    id: a\n"
                + "  - go-to: [10, 30]\n    start-with: a + 0.5s\n"
                + "  - drop-pollen:\n    start-after: a\n").play();
        sim.finished(sim.plan.step("a"), Status.CUT_SHORT, 0.5);
        sim.started(sim.step(3), 0.5);                    // "after a" counts however a ended
        assertEquals(10, sim.drive().pose().x, 0.01);
        assertEquals(30, sim.drive().pose().y, 0.01);
        assertEquals("[Step a was cut short: go-to on line 9 took over.]", sim.log.toString());
    }

    // ------------------------------------------------------------------ driving

    @Test
    public void coreDriveCommands() {
        Sim sim = new Sim(HEAD + "  - rotate: 90\n"
                + "  - translate: {forward: 10}\n"
                + "  - translate: {dx: 20}\n"
                + "  - rotate: {to: 0}\n"
                + "  - go-to: {x: 0, y: 0, heading: 180}\n"
                + "  - hold\n"
                + "  - stop\n").play();
        sim.finished(sim.step(1), Status.DONE, 0.5);      // 90 degrees at 180 a second, less the tolerance
        String calls = sim.drive().calls.toString();
        assertTrue(calls, calls.contains("E-16, 10.0)\nfollow null to (20.0, 10.0)"));
        assertEquals(0, sim.drive().pose().x, 0.01);
        assertEquals(0, sim.drive().pose().y, 0.01);
        assertEquals(180, Math.abs(sim.drive().pose().heading), 0.01);
        assertTrue(sim.drive().stopped);
        assertTrue(calls, calls.endsWith("stop\n"));
    }

    // ------------------------------------------------------------------ things going wrong

    private static final String BROKEN = "<jitbrain version=\"1\">\n"
            + "<drive class=\"example.Drive\"/>\n"
            + "<device id=\"shooter\" class=\"example.Shooter\"/>\n"
            + "<device id=\"faulty\" class=\"io.github.wicrobotics.jitbrain.runtime.PlanRunTest$Faulty\"/>\n"
            + "<condition name=\"sensor\" device=\"faulty\" method=\"sensor\"/>\n"
            + "<command name=\"jam\" device=\"faulty\" method=\"jam\"/>\n"
            + "<command name=\"mode\" device=\"faulty\" method=\"mode\"><param name=\"to\" type=\"string\"/></command>\n"
            + "<command name=\"spin-up\" device=\"shooter\" method=\"spinTo\" done-when=\"sensor\">"
            + "<param name=\"rpm\" type=\"double\"/></command>\n"
            + "</jitbrain>";

    public static final class Faulty {
        public enum Mode { FAST, EXTRA_SLOW }

        public Mode mode;

        public void jam() {
            throw new IllegalStateException("pollen jam");
        }

        public boolean sensor() {
            throw new IllegalStateException("sensor unplugged");
        }

        public void mode(Mode mode) {
            this.mode = mode;
        }
    }

    @Test
    public void aCommandThatThrowsFailsItsStepButNotTheScript() {
        Sim sim = new Sim(HEAD + "  - jam\n  - mode: extra-slow\n  - log: carried on\n", BROKEN).play();
        sim.finished(sim.step(1), Status.FAILED, 0);
        assertEquals(Faulty.Mode.EXTRA_SLOW, ((Faulty) sim.robot.device("faulty")).mode);
        assertEquals("[Step jam on line 7 failed: pollen jam, carried on]", sim.log.toString());
    }

    @Test
    public void aConditionThatThrowsFailsTheStepThatAsked() {
        Sim sim = new Sim(HEAD + "  - log: one\n    when: sensor\n  - spin-up: 100\n  - log: two\n", BROKEN).play();
        assertEquals(Status.FAILED, sim.run.status(sim.step(1)));
        assertEquals(Status.FAILED, sim.run.status(sim.step(2)));
        assertEquals("[Step log on line 7 failed: its condition could not be checked: sensor unplugged, "
                + "Step spin-up on line 9 failed: sensor unplugged, two]", sim.log.toString());
    }

    @Test
    public void stoppingEarlyStopsWhatIsRunning() {
        Sim sim = new Sim(HEAD + "  - together:\n      - follow: long\n      - shoot-pollen: {count: 10}\n  - drop-pollen\n");
        sim.play(1.0);
        assertFalse(sim.run.isOver());
        sim.run.abort();
        assertTrue(sim.run.isOver());
        assertEquals(Status.CUT_SHORT, sim.run.status(sim.step(1).children.get(0)));
        assertEquals(Status.CUT_SHORT, sim.run.status(sim.step(1).children.get(1)));
        assertEquals(Status.SKIPPED, sim.run.status(sim.step(2)));
        assertTrue(sim.midbrain().stoppedShooting);
        assertEquals(0, sim.midbrain().drops);
    }

    @Test
    public void nothingStartsBeforePlay() {
        Sim sim = new Sim(HEAD + "  - drop-pollen\n");
        sim.run.tick();
        assertFalse(sim.run.pollStart(sim.step(1)));
        assertEquals(0, sim.midbrain().drops);
        assertEquals(Status.WAITING, sim.run.status(sim.step(1)));
    }

    // ------------------------------------------------------------------ the two ways to drive a run

    /**
     * The Mercurial backend gives each step its own fiber, which asks "may I start?" and then
     * "have I finished?". Fibers are polled in no promised order, so ask in reverse here and check
     * that the outcome is exactly that of a plain tick() loop.
     */
    @Test
    public void pollingStepByStepGivesTheSameRunAsTicking() {
        String script = TestFiles.read("example.yaml");
        Sim ticked = new Sim(script).play();

        Sim polled = new Sim(script);
        polled.run.begin();
        boolean[] started = new boolean[polled.plan.steps.size()];
        while (!polled.run.isOver() && polled.run.time() < 60) {
            for (int i = polled.plan.steps.size() - 1; i >= 0; i--) {
                Step step = polled.plan.steps.get(i);
                if (!started[i]) started[i] = polled.run.pollStart(step);
                else polled.run.pollFinish(step);
            }
            polled.tick();
        }
        assertTrue(polled.run.isOver());
        for (Step step : ticked.plan.steps) {
            Step other = polled.plan.steps.get(step.index);
            assertEquals(step.toString(), ticked.run.status(step), polled.run.status(other));
            assertEquals(step.toString(), ticked.run.startedAt(step), polled.run.startedAt(other), 1e-9);
            assertEquals(step.toString(), ticked.run.finishedAt(step), polled.run.finishedAt(other), 1e-9);
        }
        assertEquals(2, polled.midbrain().shots);
    }

    @Test
    public void theLoopBackendRunsAScriptFromStartToEnd() {
        final double[] now = {0};
        final int[] loops = {0};
        final List<String> log = new ArrayList<>();
        Clock clock = new Clock() {
            @Override
            public double seconds() {
                return now[0];
            }
        };
        Mapping mapping = MappingReader.read(TestFiles.read("mapping.xml"), "mapping.xml");
        Plan plan = ScriptReader.read(HEAD + "  - follow: short\n  - log: there\n", "auto.yaml", mapping);
        new LoopBackend(Collections.<Object>singletonList(clock), new DeviceRegistry.Hardware() {
            @Override
            public Object get(DeviceDef def) {
                return new Servo();
            }
        }, getClass().getClassLoader(), clock, new PlanRun.Log() {
            @Override
            public void message(String text) {
                log.add(text + " at " + Math.round(now[0] * 10) / 10.0);
            }
        }, new LoopBackend.Host() {
            @Override
            public boolean waitForStart() {
                now[0] = 5;   // PLAY is pressed five seconds after INIT
                return true;
            }

            @Override
            public boolean isActive() {
                return now[0] < 7;   // STOP is pressed two seconds after PLAY
            }

            @Override
            public void loop(PlanRun run) {
                loops[0]++;
                now[0] += TICK;
            }
        }).run(plan, mapping);
        assertEquals("[there at 5.5]", log.toString());
        assertEquals(100, loops[0], 1);   // the loop goes on until STOP, after the last step too
    }

    @Test
    public void theLoopUpdatesPeriodicDevicesUntilStop() {
        final double[] now = {0};
        final int[] updates = {0};
        final int[] updatesAtEnd = {-1};
        final List<String> order = new ArrayList<>();
        Clock clock = new Clock() {
            @Override
            public double seconds() {
                return now[0];
            }
        };
        Periodic sensor = new Periodic() {
            @Override
            public void update() {
                updates[0]++;
                if (order.size() < 4) order.add("update");
            }
        };
        io.github.wicrobotics.jitbrain.routine.Routine routine = new io.github.wicrobotics.jitbrain.routine.Routine("x", null);
        routine.waitFor(0.5);
        routine.command("note", null).does(new Runnable() {
            @Override
            public void run() {
                updatesAtEnd[0] = updates[0];
            }
        });
        final PlanRun run = routine.build(null, clock, null);
        // the same device listed twice is updated once per loop
        LoopBackend.run(run, java.util.Arrays.asList(sensor, "not periodic", sensor), new LoopBackend.Host() {
            @Override
            public boolean waitForStart() {
                assertEquals(0, updates[0]);
                return true;
            }

            @Override
            public boolean isActive() {
                return now[0] < 2;
            }

            @Override
            public void loop(PlanRun r) {
                if (order.size() < 4) order.add("loop");
                now[0] += TICK;
            }
        });
        assertEquals("[update, loop, update, loop]", order.toString());
        assertEquals(26, updatesAtEnd[0], 1);   // sensors are read before the steps move on
        assertEquals(100, updates[0], 1);       // and still after the last step, until STOP
        assertTrue(run.isOver());
    }

    @Test
    public void progressAlongAPathNeverGoesBackwards() {
        Sim sim = new Sim(TestFiles.read("example.yaml"));
        PathGeometry path = PathGeometry.of(sim.plan.paths.get("path-1"), sim.plan.start.point());
        double progress = 0;
        for (int i = 0; i <= 50; i++) {
            double truth = i / 50.0;
            io.github.wicrobotics.jitbrain.geometry.Point on = path.pointAt(truth);
            // the robot is two inches off the path
            progress = path.progressNear(new io.github.wicrobotics.jitbrain.geometry.Point(on.x + 2, on.y), progress);
            assertEquals(truth, progress, 0.03);
        }
        assertEquals(1.0, path.progressNear(path.end(), progress), 1e-9);
        assertEquals(0.5, path.progressNear(path.start(), 0.5), 1e-9);
    }

    // ------------------------------------------------------------------ telemetry

    @Test
    public void report() {
        Sim sim = new Sim(HEAD + "  - together:\n      - follow: long\n        id: out\n      - shoot-pollen:\n"
                + "        when: shooter-ready\n        wait-at-most: 0.5s\n"
                + "  - wait: 5s\n  - drop-pollen\n");
        sim.play(3.0);
        assertEquals("[together: done,"
                + "   out (follow): done,"
                + "   shoot-pollen: SKIPPED (not ready in time),"
                + " wait: running 1.0 s,"
                + " drop-pollen: waiting]", sim.run.report().toString());
    }

    // ------------------------------------------------------------------ the mapping file against the code

    private static void refuses(String devicesAndCommands, int line, String... fragments) {
        Mapping mapping = MappingReader.read("<jitbrain version=\"1\">\n" + devicesAndCommands + "</jitbrain>", "mapping.xml");
        try {
            new DeviceRegistry(mapping, Collections.<Object>singletonList(Clock.SYSTEM), null, PlanRunTest.class.getClassLoader());
        } catch (ScriptError e) {
            assertEquals(e.getMessage(), 1, e.problems().size());
            assertEquals(e.getMessage(), line, e.problems().get(0).line);
            for (String fragment : fragments) {
                assertTrue("expected \"" + fragment + "\" in: " + e.getMessage(), e.getMessage().contains(fragment));
            }
            return;
        }
        fail("accepted:\n" + devicesAndCommands);
    }

    @Test
    public void theMappingFileIsCheckedAgainstTheRobotsCode() {
        refuses("<device id=\"a\" class=\"example.Shoter\"/>\n", 2, "the class example.Shoter does not exist");
        refuses("<drive class=\"example.Shooter\"/>\n", 2, "does not implement DriveAdapter");
        refuses("<device id=\"m\" class=\"example.Midbrain\"/>\n", 2, "none of Midbrain's constructors can be filled in",
                "(Clock, Shooter)", "must come after it");
        refuses("<servo id=\"s\" config=\"claw\"/>\n", 2, "this backend has no robot hardware");
        refuses("<device id=\"s\" class=\"example.Shooter\"/>\n<command name=\"spin\" device=\"s\" method=\"spinUp\"/>\n", 3,
                "Shooter has no method called \"spinUp\"", "Did you mean \"spinTo\"?");
        refuses("<device id=\"s\" class=\"example.Shooter\"/>\n<command name=\"spin\" device=\"s\" method=\"spinTo\"/>\n", 3,
                "Shooter has no method spinTo()", "It has spinTo(double)");
        refuses("<device id=\"s\" class=\"example.Shooter\"/>\n<command name=\"spin\" device=\"s\" method=\"spinTo\">\n"
                + "<param name=\"rpm\" type=\"string\"/>\n</command>\n", 3, "Shooter has no method spinTo(string)");
        refuses("<device id=\"s\" class=\"example.Shooter\"/>\n<condition name=\"ready\" device=\"s\" method=\"idle\"/>\n", 3,
                "needs a method that returns true or false");
        refuses("<device id=\"s\" class=\"example.Shooter\"/>\n<command name=\"spin\" device=\"s\" method=\"idle\" cancel=\"halt\"/>\n",
                3, "Shooter has no method called \"halt\"");
    }

    @Test
    public void aMissingConfiguredDeviceIsReported() {
        Mapping mapping = MappingReader.read(TestFiles.read("mapping.xml"), "mapping.xml");
        try {
            new DeviceRegistry(mapping, Collections.<Object>singletonList(Clock.SYSTEM), new DeviceRegistry.Hardware() {
                @Override
                public Object get(DeviceDef def) {
                    throw new IllegalArgumentException("Unable to find a hardware device with name \"rgbIndicator\"");
                }
            }, getClass().getClassLoader());
            fail();
        } catch (ScriptError e) {
            assertTrue(e.getMessage(), e.getMessage().contains(
                    "mapping.xml line 5: there is no servo called \"rgbIndicator\" in the Robot Configuration."));
        }
    }
}
