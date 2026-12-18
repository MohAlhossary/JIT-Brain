package example;

import io.github.wicrobotics.jitbrain.geometry.PathGeometry;
import io.github.wicrobotics.jitbrain.geometry.Pose;
import io.github.wicrobotics.jitbrain.runtime.Clock;
import io.github.wicrobotics.jitbrain.runtime.DriveAdapter;

/** A simulated drivetrain: drives paths at 40 inches a second and turns at 180 degrees a second. */
public class Drive implements DriveAdapter {
    public static final double SPEED = 40;
    public static final double TURN_SPEED = 180;

    private final Clock clock;
    private Pose pose = new Pose(0, 0, 0);
    private PathGeometry path;
    private boolean holdEnd;
    private double since;
    private Pose turnFrom;
    private Pose target;
    public boolean stopped;
    public final StringBuilder calls = new StringBuilder();

    public Drive(Clock clock) {
        this.clock = clock;
    }

    @Override
    public void setStartPose(Pose pose) {
        this.pose = pose;
        calls.append("start ").append(pose).append('\n');
    }

    @Override
    public Pose pose() {
        settle();
        return pose;
    }

    @Override
    public void follow(PathGeometry path, boolean holdEnd) {
        settle();
        this.path = path;
        this.holdEnd = holdEnd;
        this.target = null;
        this.since = clock.seconds();
        this.stopped = false;
        calls.append("follow ").append(path.spec().name).append(" to ").append(path.end()).append('\n');
    }

    @Override
    public boolean isBusy() {
        settle();
        return path != null;
    }

    @Override
    public double progress() {
        if (path == null) return 1;
        return Math.min(1, (clock.seconds() - since) * SPEED / Math.max(path.length(), 1e-9));
    }

    @Override
    public void hold(Pose pose) {
        settle();
        path = null;
        turnFrom = this.pose;
        target = pose;
        since = clock.seconds();
        stopped = false;
        calls.append("hold ").append(pose).append('\n');
    }

    @Override
    public void stop() {
        settle();
        path = null;
        target = null;
        stopped = true;
        calls.append("stop\n");
    }

    /** Moves the simulated robot to where it would be by now. */
    private void settle() {
        if (path != null) {
            double p = progress();
            pose = new Pose(path.pointAt(p).x, path.pointAt(p).y, path.headingAt(p));
            if (p >= 1) {
                path = null;
                stopped = !holdEnd;
            }
        } else if (target != null) {
            double turn = Pose.turn(turnFrom.heading, target.heading);
            double done = Math.min(Math.abs(turn), (clock.seconds() - since) * TURN_SPEED);
            pose = new Pose(target.x, target.y, turnFrom.heading + Math.signum(turn) * done);
        }
    }
}
