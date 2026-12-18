package io.github.wicrobotics.jitbrain.routine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import io.github.wicrobotics.jitbrain.geometry.Point;
import io.github.wicrobotics.jitbrain.geometry.Pose;
import io.github.wicrobotics.jitbrain.lang.Language;
import io.github.wicrobotics.jitbrain.plan.Constraint;
import io.github.wicrobotics.jitbrain.plan.HeadingSpec;
import io.github.wicrobotics.jitbrain.plan.PathSpec;
import io.github.wicrobotics.jitbrain.plan.Plan;
import io.github.wicrobotics.jitbrain.plan.Step;
import io.github.wicrobotics.jitbrain.runtime.Action;
import io.github.wicrobotics.jitbrain.runtime.Actions;
import io.github.wicrobotics.jitbrain.runtime.Clock;
import io.github.wicrobotics.jitbrain.runtime.DeviceRegistry;
import io.github.wicrobotics.jitbrain.runtime.DriveAdapter;
import io.github.wicrobotics.jitbrain.runtime.PlanRun;
import io.github.wicrobotics.jitbrain.runtime.Robot;

/**
 * A JIT Brain autonomous written in Java instead of in a script file.
 *
 * Every word of the script language has a method here with the same meaning, and a routine runs on
 * the same engine as a script ({@link PlanRun}), so the two behave identically. The difference is
 * that nothing is read at INIT: there is no script, no mapping file and no reflection, and the Java
 * compiler checks every name. {@code jitbrain emit} writes this code from a script.
 *
 * <pre>
 * Routine routine = new Routine("Blue Near", new Pose(56, 8, 90));
 * routine.path("path-1", null, at(61.9, 111.5), points(50.4, 59.7, 104.3, 11.7), null, HeadingSpec.linear(90, 90, false));
 *
 * Routine.Item drive = routine.follow("path-1");
 * Routine.Item spin = routine.command("spin-up", "shooter").does(() -&gt; shooter.spinTo(2500)).doneWhen(shooter::atSpeed);
 * spin.startWith(drive, 0.5);
 *
 * PlanRun run = routine.build(drivetrain, Clock.SYSTEM, null);
 * </pre>
 *
 * Unlike a script, a routine is not checked for steps that wait for each other in a circle.
 */
public final class Routine {
    /** One step of a routine. Its methods are the script's modifiers; each returns the step itself. */
    public final class Item {
        final Step step;

        /** The step this item stands for: ask a run about it with {@code run.status(item.step())}. */
        public Step step() {
            return step;
        }

        Item(Step step) {
            this.step = step;
        }

        /** A name for this step in messages. */
        public Item id(String id) {
            step.id = id;
            step.idGiven = true;
            return this;
        }

        /** What the command does. If it returns an {@link Action}, the step lasts until that is done. */
        public Item does(Supplier<Object> start) {
            starts.put(step, start);
            return this;
        }

        /** What the command does, when it is finished at once. */
        public Item does(final Runnable start) {
            starts.put(step, new Supplier<Object>() {
                @Override
                public Object get() {
                    start.run();
                    return null;
                }
            });
            return this;
        }

        /** The same as {@link #does(Supplier)}, for languages that cannot choose between the two {@code does}. */
        public Item calls(Supplier<Object> start) {
            return does(start);
        }

        /** The step is finished once this is true ({@code done-when} in a mapping file). */
        public Item doneWhen(BooleanSupplier done) {
            doneWhen.put(step, done);
            step.takesTime = true;
            return this;
        }

        /** What to do when {@code run-at-most} stops the step early ({@code cancel} in a mapping file). */
        public Item cancel(Runnable cancel) {
            cancels.put(step, cancel);
            step.takesTime = true;
            return this;
        }

        public Item startAfter(Item other) {
            return startAfter(other, 0);
        }

        /** Start once {@code other} has finished, plus a delay in seconds. Replaces the default order. */
        public Item startAfter(Item other, double delay) {
            step.constraints.add(new Constraint.After(other.step, delay, step.line, false));
            ownTiming.put(step, true);
            return this;
        }

        public Item startWith(Item other) {
            return startWith(other, 0);
        }

        /** Start when {@code other} starts, plus a delay in seconds. Replaces the default order. */
        public Item startWith(Item other, double delay) {
            step.constraints.add(new Constraint.With(other.step, delay, step.line, false));
            ownTiming.put(step, true);
            return this;
        }

        /** This step must have finished before {@code other} starts. Keeps the default order. */
        public Item before(Item other) {
            other.step.constraints.add(new Constraint.After(step, 0, other.step.line, false));
            return this;
        }

        /** Not before this many seconds after PLAY. Replaces the default order. */
        public Item atTime(double seconds) {
            step.constraints.add(new Constraint.AtTime(seconds, step.line));
            ownTiming.put(step, true);
            return this;
        }

        /** When the robot is this far (0 to 1) along a path it is following. Replaces the default order. */
        public Item atPath(String path, double progress) {
            step.constraints.add(new Constraint.AtLocation(path, progress, step.line));
            ownTiming.put(step, true);
            return this;
        }

        /** When the robot is within {@code within} inches of a point. Replaces the default order. */
        public Item atPoint(double x, double y, double within) {
            step.constraints.add(new Constraint.AtLocation(x, y, within, step.line));
            ownTiming.put(step, true);
            return this;
        }

        /** Only once this is true ({@code when} in a script; that word is taken in Kotlin). Keeps the default order. */
        public Item onlyWhen(BooleanSupplier condition) {
            String name = "condition-" + (conditions.size() + 1);
            conditions.put(name, condition);
            step.constraints.add(new Constraint.When(name, false, step.line));
            return this;
        }

        /** Only once this is false. Keeps the default order. */
        public Item onlyWhenNot(final BooleanSupplier condition) {
            return onlyWhen(new BooleanSupplier() {
                @Override
                public boolean getAsBoolean() {
                    return !condition.getAsBoolean();
                }
            });
        }

        /** Give up waiting for {@code when} or a place after this many seconds, and skip the step. */
        public Item waitAtMost(double seconds) {
            step.waitAtMost = seconds;
            return this;
        }

        /** With {@link #waitAtMost}: run the step late instead of skipping it ({@code if-late: run}). */
        public Item runIfLate() {
            step.runIfLate = true;
            return this;
        }

        /** Stop the step if it is still running after this many seconds. */
        public Item runAtMost(double seconds) {
            step.runAtMost = seconds;
            return this;
        }

        /** For {@code follow}: let the motors go at the end of the path instead of holding the end. */
        public Item holdEnd(boolean hold) {
            step.args.put("hold-end", hold);
            return this;
        }

        /** For {@code rotate}: how many degrees off still counts as done. */
        public Item tolerance(double degrees) {
            step.args.put("tolerance", degrees);
            return this;
        }
    }

    private final Plan plan = new Plan();
    private final Map<Step, Supplier<Object>> starts = new IdentityHashMap<>();
    private final Map<Step, BooleanSupplier> doneWhen = new IdentityHashMap<>();
    private final Map<Step, Runnable> cancels = new IdentityHashMap<>();
    private final Map<String, BooleanSupplier> conditions = new HashMap<>();
    /** Steps whose own rules replace the default order. */
    private final Map<Step, Boolean> ownTiming = new IdentityHashMap<>();
    private Step block;
    private boolean built;

    /**
     * @param name  for messages
     * @param start where the robot is placed: x and y in inches, heading in degrees
     */
    public Routine(String name, Pose start) {
        plan.name = name;
        plan.start = start;
        plan.root = new Step();
        plan.root.id = "steps";
        plan.root.command = "steps";
        plan.root.kind = Step.Kind.IN_ORDER;
        plan.root.takesTime = true;
        block = plan.root;
    }

    /** The plan this routine describes. */
    public Plan plan() {
        return plan;
    }

    // ------------------------------------------------------------------ paths

    public static Point at(double x, double y) {
        return new Point(x, y);
    }

    /** A list of points from x, y pairs: {@code points(10, 20, 30, 40)} is two points. */
    public static List<Point> points(double... xy) {
        if (xy.length % 2 != 0) throw new IllegalArgumentException("points(...) needs x, y pairs");
        List<Point> list = new ArrayList<>();
        for (int i = 0; i < xy.length; i += 2) list.add(new Point(xy[i], xy[i + 1]));
        return list;
    }

    /**
     * Defines a path.
     * @param from    where it begins, or null to begin wherever the robot is
     * @param curve   Bezier control points, or null for a straight line
     * @param through points the path must pass through instead, or null
     * @param heading how the robot faces on the way, or null to face along the path
     */
    public Routine path(String name, Point from, Point to, List<Point> curve, List<Point> through, HeadingSpec heading) {
        plan.paths.put(name, new PathSpec(name, 0, from, to, curve, through, heading, null));
        return this;
    }

    /** One part of a compound path. */
    public static PathSpec segment(Point to, List<Point> curve, List<Point> through, HeadingSpec heading) {
        return new PathSpec(null, 0, null, to, curve, through, heading, null);
    }

    /**
     * Defines a path made of several lines and curves driven as one.
     * @param heading one rule for the whole path, or null to let each segment use its own
     */
    public Routine compound(String name, Point from, HeadingSpec heading, PathSpec... segments) {
        Point to = segments[segments.length - 1].to;
        plan.paths.put(name, new PathSpec(name, 0, from, to, null, null, heading, Arrays.asList(segments)));
        return this;
    }

    // ------------------------------------------------------------------ steps

    /** Follows a path defined with {@link #path} or {@link #compound}. */
    public Item follow(String path) {
        if (!plan.paths.containsKey(path)) throw new IllegalArgumentException("there is no path called \"" + path + "\"");
        Item item = add("follow", Step.Kind.FOLLOW, Step.DRIVE, true);
        item.step.args.put("path", path);
        item.step.args.put("hold-end", true);
        return item;
    }

    /** Drives straight to a point, keeping the heading the robot has. */
    public Item goTo(double x, double y) {
        Item item = add("go-to", Step.Kind.GO_TO, Step.DRIVE, true);
        item.step.args.put("x", x);
        item.step.args.put("y", y);
        return item;
    }

    /** Drives straight to a point, turning evenly on the way to arrive facing {@code heading} degrees. */
    public Item goTo(double x, double y, double heading) {
        Item item = goTo(x, y);
        item.step.args.put("heading", heading);
        return item;
    }

    /** Moves without turning, in the robot's own directions. */
    public Item translate(double forward, double left) {
        Item item = add("translate", Step.Kind.TRANSLATE, Step.DRIVE, true);
        item.step.args.put("forward", forward);
        item.step.args.put("left", left);
        return item;
    }

    /** Moves without turning, in field directions. */
    public Item translateField(double dx, double dy) {
        Item item = add("translate", Step.Kind.TRANSLATE, Step.DRIVE, true);
        item.step.args.put("dx", dx);
        item.step.args.put("dy", dy);
        return item;
    }

    /** Turns on the spot by this many degrees, counter-clockwise. */
    public Item rotateBy(double degrees) {
        Item item = add("rotate", Step.Kind.ROTATE, Step.DRIVE, true);
        item.step.args.put("by", degrees);
        item.step.args.put("tolerance", Language.DEFAULT_ROTATE_TOLERANCE);
        return item;
    }

    /** Turns on the spot to face this heading, in degrees. */
    public Item rotateTo(double degrees) {
        Item item = add("rotate", Step.Kind.ROTATE, Step.DRIVE, true);
        item.step.args.put("to", degrees);
        item.step.args.put("tolerance", Language.DEFAULT_ROTATE_TOLERANCE);
        return item;
    }

    /** Holds where the robot is. */
    public Item hold() {
        return add("hold", Step.Kind.HOLD, Step.DRIVE, false);
    }

    /** Holds a given pose. */
    public Item hold(double x, double y, double heading) {
        Item item = hold();
        item.step.args.put("x", x);
        item.step.args.put("y", y);
        item.step.args.put("heading", heading);
        return item;
    }

    /** Lets go of the drive motors. */
    public Item stop() {
        return add("stop", Step.Kind.STOP, Step.DRIVE, false);
    }

    /** Waits. (Named waitFor because every Java object already has a {@code wait}.) */
    public Item waitFor(double seconds) {
        Item item = add("wait", Step.Kind.WAIT, null, true);
        item.step.args.put("seconds", seconds);
        return item;
    }

    public Item log(String text) {
        Item item = add("log", Step.Kind.LOG, null, false);
        item.step.args.put("text", text);
        return item;
    }

    /**
     * One of the robot's own commands. Say what it does with {@link Item#does}.
     * @param name      for messages
     * @param mechanism what it commands. A newer command for the same mechanism takes over from an
     *                  older one that is still running. Null for none.
     */
    public Item command(String name, String mechanism) {
        return add(name, Step.Kind.COMMAND, mechanism, false);
    }

    /** Starts a block whose steps all start together. Steps added next go inside it, until {@link #end}. */
    public Item together() {
        Item item = add("together", Step.Kind.TOGETHER, null, true);
        block = item.step;
        return item;
    }

    /** Starts a block whose steps run one after another. Steps added next go inside it, until {@link #end}. */
    public Item inOrder() {
        Item item = add("in-order", Step.Kind.IN_ORDER, null, true);
        block = item.step;
        return item;
    }

    /** Ends the block started last. */
    public Routine end() {
        if (block == plan.root) throw new IllegalStateException("end() without together() or inOrder()");
        block = block.parent;
        return this;
    }

    private Item add(String command, Step.Kind kind, String device, boolean takesTime) {
        if (built) throw new IllegalStateException("this routine has already been built");
        Step step = new Step();
        step.command = command;
        step.kind = kind;
        step.device = device;
        step.takesTime = takesTime;
        step.parent = block;
        block.children.add(step);
        return new Item(step);
    }

    // ------------------------------------------------------------------ running

    /**
     * Finishes the routine and returns the run that a backend then drives.
     *
     * @param drive    the drivetrain, or null if the routine has no drive steps
     * @param log      receives messages (may be null)
     * @param adapters ways to understand what commands return, such as Mercurial continuations
     */
    public PlanRun build(final DriveAdapter drive, Clock clock, PlanRun.Log log, DeviceRegistry.ResultAdapter... adapters) {
        if (block != plan.root) throw new IllegalStateException("a together() or inOrder() block was not ended with end()");
        if (!built) {
            built = true;
            number(plan.root);
            addDefaultOrder(plan.root);
        }
        final List<DeviceRegistry.ResultAdapter> understood = Arrays.asList(adapters);
        Robot robot = new Robot() {
            @Override
            public DriveAdapter drive() {
                return drive;
            }

            @Override
            public Action run(final Step step) throws Exception {
                Supplier<Object> start = starts.get(step);
                if (start == null) throw new IllegalStateException("the command \"" + step.command + "\" has no does(...)");
                Object result = start.get();
                final BooleanSupplier done = doneWhen.get(step);
                final Runnable cancel = cancels.get(step);
                return Actions.of(result, understood, done == null ? null : new Actions.Check() {
                    @Override
                    public boolean isTrue() {
                        return done.getAsBoolean();
                    }
                }, cancel == null ? null : new Actions.Stop() {
                    @Override
                    public void run() {
                        cancel.run();
                    }
                });
            }

            @Override
            public boolean condition(String name) {
                return conditions.get(name).getAsBoolean();
            }
        };
        if (drive != null) drive.setStartPose(plan.start);
        return new PlanRun(plan, robot, clock, log);
    }

    /**
     * Starts this routine now and returns it as one {@link Action}: for a command that is itself a
     * short sequence, such as "sort, spin up, feed twice". It moves on each time {@code isDone()}
     * is asked, which a running step does once per loop.
     */
    public Action action(Clock clock, PlanRun.Log log, DeviceRegistry.ResultAdapter... adapters) {
        final PlanRun run = build(null, clock, log, adapters);
        run.begin();
        run.tick();
        return new Action() {
            @Override
            public boolean isDone() {
                if (!run.isOver()) run.tick();
                return run.isOver();
            }

            @Override
            public void cancel() {
                run.abort();
            }
        };
    }

    private void number(Step step) {
        step.index = plan.steps.size();
        if (step.id == null) step.id = "step-" + step.index;
        plan.steps.add(step);
        for (Step child : step.children) number(child);
    }

    /** The same default order a script has: see LANGUAGE.md, "When a step starts". */
    private void addDefaultOrder(Step parent) {
        Step previous = null;
        for (Step child : parent.children) {
            child.constraints.add(0, new Constraint.With(parent, 0, child.line, true));
            if (parent.kind == Step.Kind.IN_ORDER && previous != null && !ownTiming.containsKey(child)) {
                child.constraints.add(1, new Constraint.After(previous, 0, child.line, true));
            }
            previous = child;
            addDefaultOrder(child);
        }
    }
}
