package org.firstinspires.ftc.teamcode.WIC;

import static dev.frozenmilk.dairy.mercurial.continuations.Continuations.expression;

import androidx.annotation.NonNull;

import com.pedropathing.drivetrain.DrivePowers;
import com.pedropathing.localization.MotionState;
import com.pedropathing.math.Pose;
import com.pedropathing.paths.Path;
import com.pedropathing.paths.PathTracker;

import org.firstinspires.ftc.robotcore.external.Telemetry;
import org.firstinspires.ftc.teamcode.pedro.Constants;

import dev.frozenmilk.dairy.mercurial.continuations.Continuation;
import dev.frozenmilk.dairy.mercurial.continuations.Continuations;
import dev.frozenmilk.dairy.mercurial.environments.Reference;
import dev.frozenmilk.dairy.mercurial.ftc.Context;
import dev.frozenmilk.dairy.mercurial.pedro.MercurialFollower;
import dev.frozenmilk.dairy.mercurial.pedro.MercurialLocalizer;
import dev.frozenmilk.dairy.mercurial.processes.Channel;
import dev.frozenmilk.dairy.mercurial.processes.EventManager;
import dev.frozenmilk.dairy.mercurial.processes.SwitchedStateMachine;
import io.github.wicrobotics.jitbrain.geometry.PathGeometry;
import io.github.wicrobotics.jitbrain.pedro.PedroPaths;
import io.github.wicrobotics.jitbrain.runtime.DriveAdapter;
import kotlin.time.TimeMark;

/**
 * Mercurial 2 drivetrain: a state machine with an idle mode, a hold-pose mode and a follow-path mode.
 * It owns the localizer: every localization update is forwarded to the state machine.
 *
 * It is also the drive JIT Brain uses (mapping.xml names this class in its drive element): the
 * {@link DriveAdapter} methods at the bottom are what the script commands follow, go-to, translate,
 * rotate, hold and stop call.
 */
public class Drivetrain extends SwitchedStateMachine implements DriveAdapter {
    private final MercurialFollower follower;
    private final MercurialLocalizer localizer;
    // latest localization update (single = only the newest value is kept)
    private final Channel<MotionState> motionStates = linkedSingleChannel();

    private final Mode idle;

    private final Telemetry.Item stateTelemetry;
    private final Telemetry.Item remainingTelemetry;

    // The path being followed right now, or null. Used by isBusy() and progress().
    private PathTracker active;
    // The same path as JIT Brain describes it (null when the path did not come from a script).
    private PathGeometry activeGeometry;
    private double progress = 1;

    // The latest stick values while a driver is driving, otherwise null.
    private DrivePowers manual;
    private final Mode manualMode;

    public Drivetrain(Context ctx) {
        follower = Constants.createMercurialFollower(ctx.hardwareMap());
        localizer = Constants.createMercurialLocalizer(ctx.hardwareMap());
        // every localizer update is forwarded to this state machine (replaces follower.update())
        localizer.addHandler(EventManager.forwardTo(this, this::sendMotionState));

        // Mercurial doesn't auto-clear telemetry: keep the item and update its value
        stateTelemetry = ctx.telemetry().addData("Drivetrain/State", "idle");
        remainingTelemetry = ctx.telemetry().addData("Drivetrain/Distance remaining", "-");

        idle = entranceMode(from -> {
            follower.idle();
            stateTelemetry.setValue("idle");
        });
        manualMode = mode(self -> {
            DrivePowers powers = manual;
            if (powers == null) return self;   // something else is about to take over
            follower.manual(powers);
            stateTelemetry.setValue("driver");
            return self;
        });
    }

    @NonNull
    @Override
    protected Mode init() {
        return idle;
    }

    //
    // public api
    //

    /** The localizer, for setting the start pose and for reading where the robot is. */
    public MercurialLocalizer localizer() {
        return localizer;
    }

    public void sendMotionState(MotionState motionState) {
        motionStates.send(motionState);
    }

    public void idle() {
        active = null;
        manual = null;
        switchTo(idle);
    }

    public void holdPose(Pose pose) {
        active = null;
        manual = null;
        switchTo(holdPoseMode(null, pose));
    }

    /**
     * Driving by hand, for TeleOp. Call it on every loop with the latest stick values, each -1 to 1.
     * The values go to Pedro's drivetrain as they are (forward, strafe, turn); if a direction comes
     * out the wrong way round, flip its sign with drive.*-scale in robot.properties.
     */
    public void drive(double forward, double strafe, double turn) {
        boolean entering = manual == null;
        manual = new DrivePowers(forward, strafe, turn);
        if (entering) {
            active = null;
            switchTo(manualMode);
        }
    }

    /** Start following and return immediately; the result (if wanted) arrives on resultChannel. */
    public void followPathAsync(Path path, boolean holdEnd, Channel<FollowResult> resultChannel) {
        PathTracker tracker = new PathTracker(path);
        manual = null;
        active = tracker;
        activeGeometry = null;
        switchTo(followPathMode(null, holdEnd, tracker, resultChannel));
    }

    /** A step for a sequence: starts following, then waits until the path finishes or is cancelled. */
    public Continuation.Builder<FollowResult> followPathSync(Path path, boolean holdEnd) {
        return expression((scope, self) -> {
            Reference.O<Channel<FollowResult>> channel = scope.o(Channel::single);
            scope.runExec(() -> followPathAsync(path, holdEnd, channel.get()));
            return Continuations.<FollowResult>receive().receive(channel);
        });
    }

    public enum FollowResult {
        Ok,
        Cancelled,
    }

    //
    // modes
    //

    private Mode holdPoseMode(TimeMark timeMark, Pose pose) {
        return mode(self -> {
            stateTelemetry.setValue("holding pose");
            // poll: only do work when a new localization update has arrived
            MotionState motionState = motionStates.poll();
            if (motionState != null) {
                return holdPoseMode(follower.hold(pose, true, motionState, timeMark), pose);
            }
            return self;
        });
    }

    private Mode followPathMode(
            TimeMark timeMark,
            boolean holdEnd,
            PathTracker tracker,
            Channel<FollowResult> resultChannel
    ) {
        return egressMode(
                self -> {
                    stateTelemetry.setValue("following path");
                    MotionState motionState = motionStates.poll();
                    if (motionState != null) {
                        TimeMark next = follower.follow(tracker, motionState, timeMark);
                        // follow() returns null once the path is complete
                        if (next == null) {
                            // only if nothing newer has replaced this path in the meantime
                            if (active == tracker) active = null;
                            remainingTelemetry.setValue("-");
                            if (resultChannel != null) resultChannel.sendIfEmpty(FollowResult.Ok);
                            return holdEnd ? holdPoseMode(null, tracker.endPose()) : idle;
                        }
                        remainingTelemetry.setValue(follower.algorithm().remainingDistance());
                        return followPathMode(next, holdEnd, tracker, resultChannel);
                    }
                    return self;
                },
                // runs if we're switched away mid-path (e.g. idle() called)
                toMode -> {
                    if (resultChannel != null) resultChannel.sendIfEmpty(FollowResult.Cancelled);
                    tracker.release();
                }
        );
    }

    //
    // JIT Brain (DriveAdapter). Scripts use inches and degrees; Pedro uses inches and radians.
    //

    @Override
    public void setStartPose(io.github.wicrobotics.jitbrain.geometry.Pose pose) {
        localizer.setPose(PedroPaths.toPedro(pose));
    }

    @Override
    public io.github.wicrobotics.jitbrain.geometry.Pose pose() {
        return PedroPaths.fromPedro(localizer.pose());
    }

    @Override
    public void follow(PathGeometry path, boolean holdEnd) {
        followPathAsync(PedroPaths.path(path), holdEnd, null);
        activeGeometry = path;
        progress = 0;
    }

    @Override
    public boolean isBusy() {
        return active != null;
    }

    @Override
    public double progress() {
        if (active == null || activeGeometry == null) return 1;
        // the nearest point of the path to the robot; never goes backwards
        progress = activeGeometry.progressNear(pose().point(), progress);
        return progress;
    }

    @Override
    public void hold(io.github.wicrobotics.jitbrain.geometry.Pose pose) {
        holdPose(PedroPaths.toPedro(pose));
    }

    @Override
    public void stop() {
        idle();
    }
}
