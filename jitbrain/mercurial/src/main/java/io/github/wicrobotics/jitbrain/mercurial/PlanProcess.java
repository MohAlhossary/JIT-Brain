package io.github.wicrobotics.jitbrain.mercurial;

import java.util.function.BooleanSupplier;

import dev.frozenmilk.dairy.mercurial.processes.SwitchedStateMachine;
import io.github.wicrobotics.jitbrain.runtime.PlanRun;

/**
 * The Mercurial process that runs a plan. It is a state machine with two modes: waiting for PLAY,
 * then running, where it moves every step on once per scheduler poll.
 *
 * Why a state machine and not one {@code waitUntil} fiber per step: Mercurial evaluates a state
 * machine's mode on every scheduler poll, but a {@code waitUntil} condition only on every third
 * (measured with MercurialFTC 2.0.1-beta1). Driven from here, a step reacts within one loop.
 */
public final class PlanProcess extends SwitchedStateMachine {
    private final Mode waiting;
    private final Mode running;
    private final Mode stopped;

    /**
     * Creating the process starts it, linked to the current fiber, as with any Mercurial state machine.
     *
     * @param playPressed becomes true when the run should begin
     * @param afterEachPoll called once per scheduler poll, after the steps have been moved on (may be null)
     */
    public PlanProcess(final PlanRun run, final BooleanSupplier playPressed, final Runnable afterEachPoll) {
        stopped = mode(self -> self);
        running = mode(self -> {
            try {
                run.tick();
                if (afterEachPoll != null) afterEachPoll.run();
            } catch (RuntimeException e) {
                // Commands that throw are handled inside PlanRun. Reaching here means something
                // unexpected: stop the robot's mechanisms rather than take the whole OpMode down.
                run.abort();
                return stopped;
            }
            return self;
        });
        waiting = mode(self -> {
            if (playPressed.getAsBoolean()) {
                run.begin();
                return running;
            }
            if (afterEachPoll != null) afterEachPoll.run();
            return self;
        });
    }

    @Override
    protected Mode init() {
        return waiting;
    }
}
