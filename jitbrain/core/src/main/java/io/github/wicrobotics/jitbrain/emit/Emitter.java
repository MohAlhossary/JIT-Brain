package io.github.wicrobotics.jitbrain.emit;

import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.plan.Plan;

/** Writes a plan as source code. */
public interface Emitter {
    /** The source file's text. */
    String emit(Plan plan, Mapping mapping);

    /** The name the file should have, such as {@code BlueNear.java}. */
    String fileName(Plan plan);
}
