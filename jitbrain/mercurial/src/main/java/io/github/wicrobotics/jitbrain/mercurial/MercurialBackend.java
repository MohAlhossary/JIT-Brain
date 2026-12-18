package io.github.wicrobotics.jitbrain.mercurial;

import com.qualcomm.robotcore.util.RobotLog;

import org.firstinspires.ftc.robotcore.external.Telemetry;

import java.util.Arrays;
import java.util.Locale;

import dev.frozenmilk.dairy.mercurial.ftc.Context;
import io.github.wicrobotics.jitbrain.geometry.Pose;
import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.plan.Plan;
import io.github.wicrobotics.jitbrain.plan.Step;
import io.github.wicrobotics.jitbrain.routine.Routine;
import io.github.wicrobotics.jitbrain.runtime.Backend;
import io.github.wicrobotics.jitbrain.runtime.Clock;
import io.github.wicrobotics.jitbrain.runtime.DeviceRegistry;
import io.github.wicrobotics.jitbrain.runtime.DriveAdapter;
import io.github.wicrobotics.jitbrain.runtime.PlanRun;

/**
 * Runs a plan inside a Mercurial program: builds the robot's devices from the mapping file, starts a
 * {@link PlanProcess} beside the robot's own Mercurial processes (drivetrain, flywheel, ...) and
 * drops to the scheduler. A command method may return a Mercurial continuation, which then runs as
 * a fiber of its own (see {@link ContinuationAdapter}).
 *
 * The rules themselves (order, limits, one command per mechanism) live in {@link PlanRun}, which
 * every backend shares, so a script behaves here exactly as it does in the desktop tests.
 */
public final class MercurialBackend implements Backend {
    static final String TAG = "JitBrain";

    private final Context ctx;
    private final ClassLoader loader;
    private final String ready;

    /**
     * @param loader the class loader that can see the robot's own classes
     * @param ready  what to show while waiting for PLAY, such as the script's name
     */
    public MercurialBackend(Context ctx, ClassLoader loader, String ready) {
        this.ctx = ctx;
        this.loader = loader;
        this.ready = ready;
    }

    @Override
    public void run(final Plan plan, Mapping mapping) {
        final Telemetry telemetry = ctx.telemetry();
        final Telemetry.Item[] items = items(telemetry);

        // Devices may ask for any of these in their constructor.
        final DeviceRegistry robot = new DeviceRegistry(mapping,
                Arrays.<Object>asList(ctx, ctx.hardwareMap(), telemetry, Clock.SYSTEM),
                new FtcHardware(ctx.hardwareMap()), loader)
                .with(new ContinuationAdapter());
        final PlanRun run = new PlanRun(plan, robot, Clock.SYSTEM, log(items));
        if (robot.drive() != null) robot.drive().setStartPose(plan.start);
        execute(ctx, plan, run, robot.drive(), items, ready);
    }

    /**
     * Runs a routine written in Java (see {@link Routine}, and "jitbrain emit") as the current
     * program: waits for PLAY, runs to the end or until STOP.
     *
     * @param drive the drivetrain, or null if the routine has no drive steps
     */
    public static void run(Context ctx, Routine routine, DriveAdapter drive) {
        final Telemetry.Item[] items = items(ctx.telemetry());
        PlanRun run = routine.build(drive, Clock.SYSTEM, log(items), new ContinuationAdapter());
        int steps = routine.plan().steps.size() - 1;
        execute(ctx, routine.plan(), run, drive, items,
                "\"" + routine.plan().name + "\" is ready: " + steps + " step" + (steps == 1 ? "" : "s") + ". Press PLAY.");
    }

    private static Telemetry.Item[] items(Telemetry telemetry) {
        return new Telemetry.Item[]{
                telemetry.addData("JIT Brain", "building the robot"),
                telemetry.addData("Running", "-"),
                telemetry.addData("Steps", "-"),
                telemetry.addData("Pose", "-"),
                telemetry.addData("Last message", "-")};
    }

    private static PlanRun.Log log(final Telemetry.Item[] items) {
        return new PlanRun.Log() {
            @Override
            public void message(String text) {
                RobotLog.ii(TAG, text);
                items[4].setValue(text);
            }
        };
    }

    private static void execute(Context ctx, final Plan plan, final PlanRun run, final DriveAdapter drive,
                                Telemetry.Item[] items, final String ready) {
        final Telemetry.Item state = items[0];
        final Telemetry.Item running = items[1];
        final Telemetry.Item counts = items[2];
        final Telemetry.Item pose = items[3];
        final double[] finishedAt = {-1};
        Runnable display = () -> {
            if (!run.hasBegun()) {
                state.setValue(ready);
            } else if (run.isOver()) {
                if (finishedAt[0] < 0) finishedAt[0] = run.time();
                state.setValue(String.format(Locale.US, "finished in %.1f s", finishedAt[0]));
            } else {
                state.setValue(String.format(Locale.US, "%.1f s", run.time()));
            }
            int done = 0;
            int waiting = 0;
            int skipped = 0;
            int failed = 0;
            StringBuilder now = new StringBuilder();
            for (Step step : plan.steps) {
                if (step.isBlock()) continue;
                switch (run.status(step)) {
                    case RUNNING:
                        if (now.length() > 0) now.append(", ");
                        now.append(step.idGiven ? step.id : step.command);
                        break;
                    case DONE: done++; break;
                    case SKIPPED: skipped++; break;
                    case CUT_SHORT: done++; break;
                    case FAILED: failed++; break;
                    default: waiting++;
                }
            }
            running.setValue(now.length() == 0 ? "-" : now.toString());
            counts.setValue(done + " done, " + waiting + " waiting"
                    + (skipped > 0 ? ", " + skipped + " SKIPPED" : "")
                    + (failed > 0 ? ", " + failed + " FAILED" : ""));
            if (drive != null) {
                Pose p = drive.pose();
                pose.setValue(String.format(Locale.US, "x %.1f  y %.1f  heading %.0f", p.x, p.y, p.heading));
            }
        };

        // The Mercurial process that runs the plan: waits for PLAY, then moves the steps on every poll.
        new PlanProcess(run, ctx::inLoop, display);

        ctx.dropToScheduler();   // until STOP, or until the 30 seconds are over
        run.abort();
    }
}
