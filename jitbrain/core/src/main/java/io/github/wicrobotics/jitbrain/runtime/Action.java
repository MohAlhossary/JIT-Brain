package io.github.wicrobotics.jitbrain.runtime;

/**
 * Something a command started that takes time, such as "shoot twice".
 * A command method may return one of these to tell JIT Brain when the step is finished.
 */
public interface Action {
    /** True once the action has finished. Asked on every loop while the step runs. */
    boolean isDone();

    /** Stop early. Called when {@code run-at-most} runs out. */
    void cancel();
}
