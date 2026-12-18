package io.github.wicrobotics.jitbrain.runtime;

import io.github.wicrobotics.jitbrain.geometry.PathGeometry;
import io.github.wicrobotics.jitbrain.geometry.Pose;

/**
 * What JIT Brain needs from a drivetrain. The class named by {@code <drive>} in the mapping file
 * implements this, usually by wrapping a path-following library.
 *
 * No method may block: each returns at once and the drivetrain carries on by itself.
 */
public interface DriveAdapter {
    /** Tells the localizer where the robot has been placed. Called once, at INIT. */
    void setStartPose(Pose pose);

    /** Where the robot is now. */
    Pose pose();

    /**
     * Starts following a path, replacing whatever the drivetrain was doing.
     * @param holdEnd keep holding the end position once the path is finished
     */
    void follow(PathGeometry path, boolean holdEnd);

    /** True from the call to {@link #follow} until that path is finished or something replaces it. */
    boolean isBusy();

    /** How far along the current path the robot is, from 0 to 1. 1 when no path is being followed. */
    double progress();

    /** Holds a pose against pushes, replacing whatever the drivetrain was doing. Also used to turn on the spot. */
    void hold(Pose pose);

    /** Lets go of the motors. */
    void stop();
}
