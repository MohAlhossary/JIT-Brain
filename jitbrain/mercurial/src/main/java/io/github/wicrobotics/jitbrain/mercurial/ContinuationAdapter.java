package io.github.wicrobotics.jitbrain.mercurial;

import dev.frozenmilk.dairy.mercurial.continuations.Continuation;
import dev.frozenmilk.dairy.mercurial.processes.ExitReason;
import dev.frozenmilk.dairy.mercurial.processes.Fiber;
import dev.frozenmilk.dairy.mercurial.processes.ProcessStatus;
import dev.frozenmilk.dairy.mercurial.processes.Spawnable;
import io.github.wicrobotics.jitbrain.runtime.Action;
import io.github.wicrobotics.jitbrain.runtime.DeviceRegistry;

/**
 * Lets a command method return Mercurial code. If the method returns a continuation (for example
 * {@code sequence(...)}), or something spawnable, JIT Brain runs it as its own fiber: the step is
 * finished when the fiber ends, and {@code run-at-most} interrupts it.
 */
public final class ContinuationAdapter implements DeviceRegistry.ResultAdapter {
    @Override
    public Action adapt(Object result) {
        final Fiber<?> fiber;
        // Not linked: a command that crashes fails its own step, not the whole OpMode.
        if (result instanceof Continuation.Builder) {
            fiber = ((Continuation.Builder<?>) result).spawnable().spawn();
        } else if (result instanceof Spawnable) {
            fiber = ((Spawnable<?>) result).spawn();
        } else {
            return null;
        }
        return new Action() {
            @Override
            public boolean isDone() {
                ProcessStatus status = fiber.status();
                if (status.alive()) return false;
                if (status instanceof ExitReason.Exceptionally) {
                    Throwable e = ((ExitReason.Exceptionally) status).getE();
                    throw new IllegalStateException(e.getMessage() != null ? e.getMessage() : e.toString(), e);
                }
                return true;
            }

            @Override
            public void cancel() {
                if (fiber.status().alive()) fiber.exit(ExitReason.interrupt);
            }
        };
    }
}
