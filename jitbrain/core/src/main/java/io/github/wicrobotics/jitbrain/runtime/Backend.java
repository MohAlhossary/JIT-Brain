package io.github.wicrobotics.jitbrain.runtime;

import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.plan.Plan;

/**
 * Something that can run a plan on a robot. One backend exists per scheduler: Mercurial today, and a
 * plain loop ({@link LoopBackend}) for robots without it.
 */
public interface Backend {
    /** Builds the robot's devices from the mapping and runs the plan to its end, or until stopped. */
    void run(Plan plan, Mapping mapping);
}
