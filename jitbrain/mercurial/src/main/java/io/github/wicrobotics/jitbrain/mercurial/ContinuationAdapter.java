package io.github.wicrobotics.jitbrain.mercurial;

import dev.frozenmilk.dairy.mercurial.continuations.Continuation;
import dev.frozenmilk.dairy.mercurial.processes.ExitReason;
import dev.frozenmilk.dairy.mercurial.processes.Fiber;
import dev.frozenmilk.dairy.mercurial.processes.ProcessStatus;
import io.github.wicrobotics.jitbrain.runtime.Action;
import io.github.wicrobotics.jitbrain.runtime.DeviceRegistry;

/**
 * Lets a command method return Mercurial code. If the method returns a continuation (for example
 * {@code sequence(...)}), JIT Brain runs it as its own fiber: the step is finished when the fiber
 * ends, and {@code run-at-most} interrupts it.
 *
 * The fiber is not handed to Mercurial's scheduler; the step polls it. Mercurial stops the whole
 * OpMode when any scheduled fiber throws. Polled from here, a command that throws fails its own step
 * and the rest of the script carries on, like every other command.
 */
public final class ContinuationAdapter implements DeviceRegistry.ResultAdapter {
    @Override
    public Action adapt(Object result) {
        if (!(result instanceof Continuation.Builder)) return null;
        final Fiber<Object> fiber = new Fiber<>(((Continuation.Builder<?>) result).compile());
        return new Action() {
            @Override
            public boolean isDone() {
                ProcessStatus status;
                try {
                    status = fiber.poll();
                } catch (RuntimeException e) {
                    throw failure(e);
                }
                if (status.alive()) return false;
                if (status instanceof ExitReason.Exceptionally) throw failure(((ExitReason.Exceptionally) status).getE());
                return true;
            }

            @Override
            public void cancel() {
                if (!fiber.status().alive()) return;
                fiber.exit(ExitReason.interrupt);
                if (fiber.status().alive()) {
                    // The fiber traps exits: give it one poll to tidy up, then insist.
                    try {
                        fiber.poll();
                    } catch (RuntimeException ignored) {
                        // it is being stopped anyway
                    }
                    if (fiber.status().alive()) fiber.exit(ExitReason.kill);
                }
            }
        };
    }

    private static IllegalStateException failure(Throwable e) {
        return new IllegalStateException(e.getMessage() != null ? e.getMessage() : e.toString(), e);
    }
}
