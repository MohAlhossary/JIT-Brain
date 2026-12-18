package io.github.wicrobotics.jitbrain.mercurial;

import static dev.frozenmilk.dairy.mercurial.continuations.Continuations.exec;
import static dev.frozenmilk.dairy.mercurial.continuations.Continuations.sequence;
import static dev.frozenmilk.dairy.mercurial.continuations.Continuations.waitUntil;

import com.qualcomm.robotcore.util.RobotLog;

import org.firstinspires.ftc.robotcore.external.Telemetry;

import java.util.Arrays;
import java.util.Locale;

import dev.frozenmilk.dairy.mercurial.ftc.Context;
import io.github.wicrobotics.jitbrain.geometry.Pose;
import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.plan.Plan;
import io.github.wicrobotics.jitbrain.plan.Step;
import io.github.wicrobotics.jitbrain.runtime.Backend;
import io.github.wicrobotics.jitbrain.runtime.Clock;
import io.github.wicrobotics.jitbrain.runtime.DeviceRegistry;
import io.github.wicrobotics.jitbrain.runtime.PlanRun;

/**
 * Runs a plan as Mercurial fibers: one fiber per step, each waiting for its turn and then for its
 * end. The rules themselves (order, limits, one command per mechanism) live in {@link PlanRun}, which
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
        final Telemetry.Item state = telemetry.addData("JIT Brain", "building the robot");
        final Telemetry.Item running = telemetry.addData("Running", "-");
        final Telemetry.Item counts = telemetry.addData("Steps", "-");
        final Telemetry.Item pose = telemetry.addData("Pose", "-");
        final Telemetry.Item last = telemetry.addData("Last message", "-");

        // Devices may ask for any of these in their constructor.
        final DeviceRegistry robot = new DeviceRegistry(mapping,
                Arrays.<Object>asList(ctx, ctx.hardwareMap(), telemetry, Clock.SYSTEM),
                new FtcHardware(ctx.hardwareMap()), loader)
                .with(new ContinuationAdapter());
        final PlanRun run = new PlanRun(plan, robot, Clock.SYSTEM, new PlanRun.Log() {
            @Override
            public void message(String text) {
                RobotLog.ii(TAG, text);
                last.setValue(text);
            }
        });
        if (robot.drive() != null) robot.drive().setStartPose(plan.start);

        // PLAY starts the clock.
        sequence(waitUntil(ctx::inLoop), exec(run::begin)).spawnable().spawnLink();

        // One fiber per step: wait until the step may start (this starts it), then until it has finished.
        for (final Step step : plan.steps) {
            sequence(
                    waitUntil(() -> run.pollStart(step)),
                    waitUntil(() -> run.pollFinish(step))
            ).spawnable().spawnLink();
        }

        // Telemetry: a fiber that is polled on every loop and never finishes.
        final double[] finishedAt = {-1};
        waitUntil(() -> {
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
            if (robot.drive() != null) {
                Pose p = robot.drive().pose();
                pose.setValue(String.format(Locale.US, "x %.1f  y %.1f  heading %.0f", p.x, p.y, p.heading));
            }
            return false;
        }).spawnable().spawnLink();

        ctx.dropToScheduler();   // until STOP, or until the 30 seconds are over
        run.abort();
    }
}
