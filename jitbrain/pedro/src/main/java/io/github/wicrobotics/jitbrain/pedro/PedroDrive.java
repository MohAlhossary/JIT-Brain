package io.github.wicrobotics.jitbrain.pedro;

import com.pedropathing.follower.Follower;

import io.github.wicrobotics.jitbrain.geometry.PathGeometry;
import io.github.wicrobotics.jitbrain.geometry.Pose;
import io.github.wicrobotics.jitbrain.runtime.DriveAdapter;
import io.github.wicrobotics.jitbrain.runtime.Periodic;

/**
 * Drives a robot with a Pedro Pathing {@link Follower} and nothing else: no Mercurial.
 * This is the drive for JIT Brain's plain-loop backend.
 *
 * To use it, give the mapping file a small class of your own that builds your tuned follower:
 * <pre>
 * public class Drive extends PedroDrive {
 *     public Drive(HardwareMap hardwareMap) {
 *         super(Constants.create(hardwareMap));
 *     }
 * }
 * </pre>
 * and name it in mapping.xml: {@code <drive class="org.firstinspires.ftc.teamcode.Drive"/>}.
 */
public class PedroDrive implements DriveAdapter, Periodic {
    private final Follower follower;

    // The path being followed, as JIT Brain describes it, and how far along it the robot was last seen.
    private PathGeometry path;
    private double progress = 1;
    private boolean holdEnd;

    public PedroDrive(Follower follower) {
        this.follower = follower;
    }

    public Follower follower() {
        return follower;
    }

    /** Once per loop: Pedro reads the localizer and powers the wheels. */
    @Override
    public void update() {
        follower.update();
        if (path != null && !follower.following()) {
            // the path has just finished; Pedro holds the end or lets go, as the follower's own
            // holdEnd setting says, so make it what the step asked for
            Pose end = new Pose(path.end().x, path.end().y, path.headingAt(1));
            path = null;
            progress = 1;
            if (holdEnd) follower.hold(PedroPaths.toPedro(end));
            else follower.stop();
        }
    }

    @Override
    public void setStartPose(Pose pose) {
        follower.setPose(PedroPaths.toPedro(pose));
    }

    @Override
    public Pose pose() {
        return PedroPaths.fromPedro(follower.pose());
    }

    @Override
    public void follow(PathGeometry path, boolean holdEnd) {
        this.path = path;
        this.holdEnd = holdEnd;
        this.progress = 0;
        follower.follow(PedroPaths.path(path));
    }

    @Override
    public boolean isBusy() {
        return path != null && follower.following();
    }

    @Override
    public double progress() {
        if (path == null) return 1;
        progress = path.progressNear(pose().point(), progress);
        return progress;
    }

    @Override
    public void hold(Pose pose) {
        path = null;
        follower.hold(PedroPaths.toPedro(pose));
    }

    @Override
    public void stop() {
        path = null;
        follower.stop();
        // Pedro's stop() takes effect at its next update(); cut the wheel power now as well
        follower.drivetrain.stop();
    }
}
