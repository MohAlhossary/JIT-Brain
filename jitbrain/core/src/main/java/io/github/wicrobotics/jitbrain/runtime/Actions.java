package io.github.wicrobotics.jitbrain.runtime;

import java.util.List;

/** Turns what a command returned into the {@link Action} its step waits for. */
public final class Actions {
    /** Tells whether a command is finished; used for {@code done-when}. */
    public interface Check {
        boolean isTrue() throws Exception;
    }

    /** Something to run when a step is stopped early; used for {@code cancel}. */
    public interface Stop {
        void run() throws Exception;
    }

    private Actions() {
    }

    /**
     * @param result   what the command method returned (may be null)
     * @param adapters ways to understand results that are not an {@link Action}
     * @param doneWhen the step is finished only once this is true as well (may be null)
     * @param cancel   run when the step is stopped early (may be null)
     * @return what the step should wait for, or null when the command is already finished
     */
    public static Action of(Object result, List<DeviceRegistry.ResultAdapter> adapters, final Check doneWhen,
                            final Stop cancel) throws Exception {
        Action inner = null;
        if (result instanceof Action) {
            inner = (Action) result;
        } else if (result != null) {
            for (DeviceRegistry.ResultAdapter adapter : adapters) {
                inner = adapter.adapt(result);
                if (inner != null) break;
            }
        }
        if (inner == null && doneWhen == null && cancel == null) return null;

        final Action running = inner;
        return new Action() {
            @Override
            public boolean isDone() {
                if (running != null && !running.isDone()) return false;
                if (doneWhen == null) return true;
                try {
                    return doneWhen.isTrue();
                } catch (RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new IllegalStateException(e.getMessage(), e);
                }
            }

            @Override
            public void cancel() {
                if (running != null) running.cancel();
                if (cancel == null) return;
                try {
                    cancel.run();
                } catch (RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new IllegalStateException(e.getMessage(), e);
                }
            }
        };
    }
}
