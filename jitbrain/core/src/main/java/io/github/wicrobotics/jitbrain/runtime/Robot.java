package io.github.wicrobotics.jitbrain.runtime;

import io.github.wicrobotics.jitbrain.plan.Step;

/**
 * Everything a running script touches on the robot: the drive, the robot's own commands and its
 * conditions. {@link DeviceRegistry} is the real one, built from a mapping file; tests use a fake.
 */
public interface Robot {
    /** The drivetrain, or null when the mapping file has no {@code <drive>}. */
    DriveAdapter drive();

    /**
     * Runs a command from the mapping file.
     * @return what is still going on, or null when the command is already finished
     */
    Action run(Step step) throws Exception;

    /** The value of a condition from the mapping file. */
    boolean condition(String name) throws Exception;
}
