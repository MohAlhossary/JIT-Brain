package io.github.wicrobotics.jitbrain.runtime;

/**
 * The lowest-level way to move a drivetrain: three powers from -1 to 1.
 * Like {@link Localizer}, this is for a follower built into JIT Brain later; the Mercurial and Pedro
 * adapters do not use it.
 */
public interface DriveOutput {
    /**
     * @param forward towards the front of the robot
     * @param strafe  towards the robot's left
     * @param turn    counter-clockwise
     */
    void drive(double forward, double strafe, double turn);
}
