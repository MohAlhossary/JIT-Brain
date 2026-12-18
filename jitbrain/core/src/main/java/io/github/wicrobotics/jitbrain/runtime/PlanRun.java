package io.github.wicrobotics.jitbrain.runtime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.wicrobotics.jitbrain.geometry.PathGeometry;
import io.github.wicrobotics.jitbrain.geometry.Point;
import io.github.wicrobotics.jitbrain.geometry.Pose;
import io.github.wicrobotics.jitbrain.plan.Constraint;
import io.github.wicrobotics.jitbrain.plan.HeadingSpec;
import io.github.wicrobotics.jitbrain.plan.PathSpec;
import io.github.wicrobotics.jitbrain.plan.Plan;
import io.github.wicrobotics.jitbrain.plan.Step;

/**
 * One run of a plan: the single place that decides when each step starts and when it is finished.
 *
 * It holds no threads and never waits. A backend calls {@link #tick} once per loop: the Mercurial
 * backend from a Mercurial process, {@link LoopBackend} from a plain loop. (A backend may instead ask
 * about single steps with {@link #pollStart} and {@link #pollFinish}; the outcome is the same, because
 * a step that starts or finishes lets the steps waiting for it react in the same instant.) Because
 * every backend goes through this class, a script behaves the same on all of them. LANGUAGE.md,
 * "What happens while the script runs", describes the behaviour.
 */
public final class PlanRun {
    /** Where a step is in its life. */
    public enum Status {
        /** Its turn has not come yet. */
        WAITING,
        /** Its turn has come; it is waiting for {@code when} or {@code at-location}. */
        READY,
        RUNNING,
        DONE,
        /** {@code wait-at-most} ran out, or the block it is in was stopped before it started. */
        SKIPPED,
        /** Stopped by {@code run-at-most}, or replaced by a newer command for the same mechanism. */
        CUT_SHORT,
        /** Its command threw an error. */
        FAILED;

        public boolean isFinished() {
            return this == DONE || this == SKIPPED || this == CUT_SHORT || this == FAILED;
        }
    }

    /** Receives the messages a run produces: {@code log} steps, skips, failures. */
    public interface Log {
        void message(String text);
    }

    private static final class State {
        Status status = Status.WAITING;
        double readyAt;
        double startedAt;
        double finishedAt;
        boolean late;
        Action action;
        String note;
    }

    private final Plan plan;
    private final Robot robot;
    private final Clock clock;
    private final Log log;
    private final State[] states;
    private double playedAt = Double.NaN;
    /** A step started or finished since the steps were last all looked at. */
    private boolean changed;
    private boolean settling;

    /** The step that currently owns each mechanism. */
    private final Map<String, Step> owner = new HashMap<>();
    /** The path the drive is following for a {@code follow} step, or null. */
    private String followingPath;
    private final Set<String> finishedPaths = new HashSet<>();
    /**
     * Where the drive was last told to end up, or null when that is not known (after {@code stop}, or
     * after a drive step was cut short). Relative moves are measured from here rather than from the
     * sensors, so that the small error left by each move does not add up over a long script.
     */
    private Pose aim;

    public PlanRun(Plan plan, Robot robot, Clock clock, Log log) {
        this.plan = plan;
        this.robot = robot;
        this.clock = clock;
        this.log = log;
        this.states = new State[plan.steps.size()];
        for (int i = 0; i < states.length; i++) states[i] = new State();
    }

    // ------------------------------------------------------------------ for backends

    /** PLAY was pressed: time zero for {@code at-time}. */
    public void begin() {
        if (hasBegun()) return;
        playedAt = clock.seconds();
        State root = state(plan.root);
        root.status = Status.RUNNING;
        root.startedAt = 0;
        aim = plan.start;
    }

    public boolean hasBegun() {
        return !Double.isNaN(playedAt);
    }

    /** Seconds since PLAY. */
    public double time() {
        return hasBegun() ? clock.seconds() - playedAt : 0;
    }

    /**
     * Starts the step if its rules allow it now.
     * @return true once the step is no longer waiting: it is running, or it finished or was skipped
     */
    public boolean pollStart(Step step) {
        if (!hasBegun()) return false;
        boolean started = advanceStart(step);
        settle();
        return started;
    }

    private boolean advanceStart(Step step) {
        State st = state(step);
        double now = time();
        if (st.status == Status.WAITING && orderMet(step, now)) {
            st.status = Status.READY;
            st.readyAt = now;
        }
        if (st.status == Status.READY) {
            boolean conditions;
            try {
                conditions = conditionsMet(step);
            } catch (Exception e) {
                fail(step, "its condition could not be checked: " + describe(e));
                return true;
            }
            if (conditions) {
                start(step, now);
            } else if (step.waitAtMost >= 0 && now - st.readyAt >= step.waitAtMost) {
                if (step.runIfLate) {
                    st.late = true;
                    say(name(step) + " waited " + seconds(step.waitAtMost) + " and is running late.");
                    start(step, now);
                } else {
                    say(name(step) + " was skipped: still not ready after " + seconds(step.waitAtMost) + ".");
                    skip(step, now, "not ready in time");
                }
            }
        }
        return st.status != Status.WAITING && st.status != Status.READY;
    }

    /**
     * Checks whether a running step has finished, and stops it if {@code run-at-most} has run out.
     * @return true once the step has finished, whatever the outcome
     */
    public boolean pollFinish(Step step) {
        advanceFinish(step);
        settle();
        return state(step).status.isFinished();
    }

    private boolean advanceFinish(Step step) {
        State st = state(step);
        if (st.status != Status.RUNNING) return st.status.isFinished();
        double now = time();
        boolean done;
        try {
            if (step.isBlock()) {
                done = true;
                for (Step child : step.children) done &= state(child).status.isFinished();
            } else {
                done = st.action == null || st.action.isDone();
            }
        } catch (Exception e) {
            fail(step, describe(e));
            return true;
        }
        if (done) {
            finish(step, Status.DONE, now, null);
        } else if (step.runAtMost >= 0 && now - st.startedAt >= step.runAtMost) {
            say(name(step) + " was stopped after " + seconds(step.runAtMost) + ".");
            cutShort(step, now, "ran out of time");
        }
        return st.status.isFinished();
    }

    /** Moves every step as far as it can go right now. For backends that run a plain loop. */
    public void tick() {
        if (!hasBegun()) return;
        changed = true;
        settle();
    }

    /**
     * After any step started or finished, lets every step that was waiting for that react at once.
     * This is what makes a run the same whichever step a backend happens to ask about first.
     */
    private void settle() {
        if (settling) return;
        settling = true;
        try {
            for (int pass = 0; changed && pass <= plan.steps.size(); pass++) {
                changed = false;
                for (Step step : plan.steps) {
                    if (!state(step).status.isFinished() && advanceStart(step)) advanceFinish(step);
                }
            }
        } finally {
            settling = false;
        }
    }

    /** True once every step has finished. */
    public boolean isOver() {
        return state(plan.root).status.isFinished();
    }

    /** Stops everything that is still running. Called when the OpMode is stopped early. */
    public void abort() {
        if (hasBegun() && !isOver()) cutShort(plan.root, time(), "stopped");
    }

    // ------------------------------------------------------------------ for display

    public Status status(Step step) {
        return state(step).status;
    }

    /** True when the step started only because {@code if-late: run} said so. */
    public boolean wasLate(Step step) {
        return state(step).late;
    }

    /** Seconds after PLAY at which the step started (meaningless while it is still waiting). */
    public double startedAt(Step step) {
        return state(step).startedAt;
    }

    public double finishedAt(Step step) {
        return state(step).finishedAt;
    }

    /** One line per step, for telemetry: {@code "drive (follow): running 1.2 s"}. */
    public List<String> report() {
        List<String> lines = new ArrayList<>();
        double now = time();
        for (Step step : plan.steps) {
            if (step == plan.root) continue;
            State st = state(step);
            StringBuilder sb = new StringBuilder();
            for (Step p = step.parent; p != plan.root && p != null; p = p.parent) sb.append("  ");
            sb.append(step.idGiven ? step.id + " (" + step.command + ")" : step.command).append(": ");
            switch (st.status) {
                case WAITING: sb.append("waiting"); break;
                case READY: sb.append("waiting for its condition ").append(seconds(now - st.readyAt)); break;
                case RUNNING: sb.append("running ").append(seconds(now - st.startedAt)); break;
                case DONE: sb.append("done"); break;
                case SKIPPED: sb.append("SKIPPED"); break;
                case CUT_SHORT: sb.append("CUT SHORT"); break;
                default: sb.append("FAILED");
            }
            if (st.late) sb.append(" (started late)");
            if (st.note != null) sb.append(" (").append(st.note).append(')');
            lines.add(sb.toString());
        }
        return lines;
    }

    // ------------------------------------------------------------------ rules

    private boolean orderMet(Step step, double now) {
        for (Constraint c : step.constraints) {
            if (c instanceof Constraint.After) {
                Constraint.After after = (Constraint.After) c;
                State other = state(after.step);
                if (!other.status.isFinished() || now < other.finishedAt + after.delay) return false;
            } else if (c instanceof Constraint.With) {
                Constraint.With with = (Constraint.With) c;
                State other = state(with.step);
                boolean started = other.status == Status.RUNNING || other.status.isFinished();
                if (!started || now < other.startedAt + with.delay) return false;
            } else if (c instanceof Constraint.AtTime) {
                if (now < ((Constraint.AtTime) c).seconds) return false;
            }
        }
        return true;
    }

    private boolean conditionsMet(Step step) throws Exception {
        for (Constraint c : step.constraints) {
            if (c instanceof Constraint.When) {
                Constraint.When when = (Constraint.When) c;
                if (robot.condition(when.condition) == when.negate) return false;
            } else if (c instanceof Constraint.AtLocation) {
                Constraint.AtLocation at = (Constraint.AtLocation) c;
                if (at.path != null) {
                    boolean there = at.path.equals(followingPath) && drive().progress() >= at.progress;
                    // A path that ended before the robot got that far will not get any further.
                    if (!there && !finishedPaths.contains(at.path)) return false;
                } else if (drive().pose().point().distanceTo(new Point(at.x, at.y)) > at.within) {
                    return false;
                }
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ starting and finishing

    private void start(Step step, double now) {
        State st = state(step);
        st.status = Status.RUNNING;
        st.startedAt = now;
        changed = true;
        if (step.device != null) {
            // One mechanism, one command: the newer step takes over from an older one still running.
            Step previous = owner.remove(step.device);
            if (previous != null && state(previous).status == Status.RUNNING) {
                say(name(previous) + " was cut short: " + label(step) + " took over.");
                finish(previous, Status.CUT_SHORT, now, "replaced by " + label(step));
            }
        }
        try {
            st.action = begin(step, now);
        } catch (Exception e) {
            fail(step, describe(e));
            return;
        }
        if (step.isBlock()) {
            if (step.children.isEmpty()) finish(step, Status.DONE, now, null);
        } else if (st.action == null) {
            finish(step, Status.DONE, now, null);
        } else if (step.device != null) {
            owner.put(step.device, step);
        }
    }

    /** Does what the step says. Returns what is still going on, or null for a step that is already done. */
    private Action begin(final Step step, final double now) throws Exception {
        switch (step.kind) {
            case FOLLOW: {
                String name = (String) step.args.get("path");
                PathSpec spec = plan.paths.get(name);
                PathGeometry path = PathGeometry.of(spec, drive().pose().point());
                drive().follow(path, (Boolean) step.args.get("hold-end"));
                followingPath = name;
                aim = new Pose(path.end().x, path.end().y, path.headingAt(1));
                return driving();
            }
            case GO_TO: {
                double heading = step.has("heading") ? step.number("heading") : from().heading;
                driveLine(new Pose(step.number("x"), step.number("y"), heading));
                return driving();
            }
            case TRANSLATE: {
                Pose from = from();
                double dx;
                double dy;
                if (step.has("forward")) {
                    double forward = step.number("forward");
                    double left = step.number("left");
                    double h = Math.toRadians(from.heading);
                    dx = forward * Math.cos(h) - left * Math.sin(h);
                    dy = forward * Math.sin(h) + left * Math.cos(h);
                } else {
                    dx = step.number("dx");
                    dy = step.number("dy");
                }
                driveLine(new Pose(from.x + dx, from.y + dy, from.heading));
                return driving();
            }
            case ROTATE: {
                Pose from = from();
                final double target = step.has("to") ? step.number("to") : from.heading + step.number("by");
                final double tolerance = step.number("tolerance");
                aim = new Pose(from.x, from.y, target);
                drive().hold(aim);
                followingPath = null;
                return new Action() {
                    @Override
                    public boolean isDone() {
                        return Math.abs(Pose.turn(drive().pose().heading, target)) <= tolerance;
                    }

                    @Override
                    public void cancel() {
                        drive().hold(drive().pose());
                    }
                };
            }
            case HOLD:
                aim = step.has("x")
                        ? new Pose(step.number("x"), step.number("y"), step.number("heading"))
                        : drive().pose();
                drive().hold(aim);
                followingPath = null;
                return null;
            case STOP:
                drive().stop();
                followingPath = null;
                aim = null;
                return null;
            case WAIT: {
                final double until = now + step.number("seconds");
                return new Action() {
                    @Override
                    public boolean isDone() {
                        return time() >= until;
                    }

                    @Override
                    public void cancel() {
                    }
                };
            }
            case LOG:
                say((String) step.args.get("text"));
                return null;
            case TOGETHER:
            case IN_ORDER:
                return null;
            default:
                return robot.run(step);
        }
    }

    /** Where a relative move starts from: where the drive was last told to be, else where it is. */
    private Pose from() {
        return aim != null ? aim : drive().pose();
    }

    /** Drives in a straight line from where the robot really is to the given pose, turning on the way. */
    private void driveLine(Pose to) {
        Pose here = drive().pose();
        HeadingSpec heading = Math.abs(Pose.turn(here.heading, to.heading)) < 1e-9
                ? HeadingSpec.constant(to.heading)
                : HeadingSpec.linear(here.heading, to.heading, false);
        PathSpec line = new PathSpec(null, 0, here.point(), to.point(), null, null, heading, null);
        drive().follow(PathGeometry.of(line, here.point()), true);
        followingPath = null;
        aim = to;
    }

    private Action driving() {
        return new Action() {
            @Override
            public boolean isDone() {
                return !drive().isBusy();
            }

            @Override
            public void cancel() {
                drive().hold(drive().pose());
            }
        };
    }

    private void finish(Step step, Status outcome, double now, String note) {
        State st = state(step);
        st.status = outcome;
        st.finishedAt = now;
        st.action = null;
        changed = true;
        if (note != null) st.note = note;
        if (step.device != null && owner.get(step.device) == step) owner.remove(step.device);
        // A drive step that did not end normally leaves the robot somewhere other than planned.
        if (Step.DRIVE.equals(step.device) && outcome != Status.DONE) aim = null;
        if (step.kind == Step.Kind.FOLLOW) {
            String path = (String) step.args.get("path");
            finishedPaths.add(path);
            if (path.equals(followingPath) && outcome != Status.DONE) followingPath = null;
        }
    }

    private void skip(Step step, double now, String note) {
        State st = state(step);
        st.startedAt = now;
        finish(step, Status.SKIPPED, now, note);
        for (Step child : step.children) skip(child, now, null);
    }

    /** Stops a running step. For a block: stops what is running in it and skips what has not started. */
    private void cutShort(Step step, double now, String note) {
        State st = state(step);
        for (Step child : step.children) {
            Status s = state(child).status;
            if (s == Status.RUNNING) cutShort(child, now, null);
            else if (!s.isFinished()) skip(child, now, null);
        }
        Action action = st.action;
        finish(step, Status.CUT_SHORT, now, note);
        if (action != null) {
            try {
                action.cancel();
            } catch (Exception e) {
                say(name(step) + " could not be stopped cleanly: " + describe(e));
            }
        }
    }

    private void fail(Step step, String why) {
        double now = time();
        State st = state(step);
        if (st.status == Status.WAITING || st.status == Status.READY) st.startedAt = now;
        say(name(step) + " failed: " + why);
        finish(step, Status.FAILED, now, why);
    }

    // ------------------------------------------------------------------ small helpers

    private DriveAdapter drive() {
        DriveAdapter drive = robot.drive();
        if (drive == null) throw new IllegalStateException("this robot has no drive (the mapping file has no <drive>)");
        return drive;
    }

    private State state(Step step) {
        return states[step.index];
    }

    private void say(String text) {
        if (log != null) log.message(text);
    }

    private static String label(Step step) {
        if (step.idGiven) return step.id;
        return step.line > 0 ? step.command + " on line " + step.line : step.command;
    }

    private static String name(Step step) {
        return "Step " + label(step);
    }

    private static String seconds(double s) {
        return (Math.round(s * 10) / 10.0) + " s";
    }

    private static String describe(Exception e) {
        Throwable cause = e;
        while (cause.getCause() != null && (cause instanceof java.lang.reflect.InvocationTargetException
                || cause.getMessage() == null)) {
            cause = cause.getCause();
        }
        return cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
    }
}
