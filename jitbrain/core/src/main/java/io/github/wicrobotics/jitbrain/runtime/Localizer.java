package io.github.wicrobotics.jitbrain.runtime;

import io.github.wicrobotics.jitbrain.geometry.Pose;

/**
 * Where the robot is, from its sensors (odometry pods, a Pinpoint, an OTOS, vision, ...).
 * Not used by the Mercurial and Pedro adapters, which bring their own. It exists so that a follower
 * built into JIT Brain can later replace them: see README, "Staying independent".
 */
public interface Localizer {
    /** Called once per loop, before the pose is read. */
    void update();

    Pose pose();

    /** Inches per second along x and y, and degrees per second of turn, in field directions. */
    Pose velocity();

    void setPose(Pose pose);
}
