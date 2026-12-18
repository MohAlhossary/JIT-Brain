package org.firstinspires.ftc.teamcode.WIC;

import static dev.frozenmilk.dairy.mercurial.continuations.Continuations.expression;

import androidx.annotation.NonNull;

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
import dev.frozenmilk.dairy.mercurial.processes.Channel;
import dev.frozenmilk.dairy.mercurial.processes.SwitchedStateMachine;
import kotlin.time.TimeMark;

/**
 * Mercurial 2 drivetrain: a state machine with an idle mode, a hold-pose mode and a follow-path mode.
 * It does not read the localizer itself; whoever creates it forwards MotionStates in with
 * {@link #sendMotionState(MotionState)} (see AutoPathMerc).
 */
public class Drivetrain extends SwitchedStateMachine {
    private final MercurialFollower follower;
    // latest localization update (single = only the newest value is kept)
    private final Channel<MotionState> motionStates = linkedSingleChannel();

    private final Mode idle;

    private final Telemetry.Item stateTelemetry;
    private final Telemetry.Item remainingTelemetry;

    public Drivetrain(Context ctx) {
        follower = Constants.createMercurialFollower(ctx.hardwareMap());

        // Mercurial doesn't auto-clear telemetry: keep the item and update its value
        stateTelemetry = ctx.telemetry().addData("Drivetrain/State", "idle");
        remainingTelemetry = ctx.telemetry().addData("Drivetrain/Distance remaining", "-");

        idle = entranceMode(from -> {
            follower.idle();
            stateTelemetry.setValue("idle");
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

    public void sendMotionState(MotionState motionState) {
        motionStates.send(motionState);
    }

    public void idle() {
        switchTo(idle);
    }

    public void holdPose(Pose pose) {
        switchTo(holdPoseMode(null, pose));
    }

    /** Start following and return immediately; the result (if wanted) arrives on resultChannel. */
    public void followPathAsync(Path path, boolean holdEnd, Channel<FollowResult> resultChannel) {
        switchTo(followPathMode(null, holdEnd, new PathTracker(path), resultChannel));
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
}
