package io.github.wicrobotics.jitbrain.mercurial;

import dev.frozenmilk.dairy.mercurial.processes.SwitchedStateMachine;

/**
 * Runs a piece of code once per scheduler poll, which is once per robot loop: the place for
 * TeleOp's "read the gamepad, decide, act".
 *
 * Why not Mercurial's {@code loop(exec(...))}: that body runs only on every fourth scheduler poll
 * (measured with MercurialFTC 2.0.1-beta1), which makes the sticks feel slow. A state machine's
 * mode runs on every poll.
 */
public final class EveryLoop extends SwitchedStateMachine {
    private final Mode running;

    /** Creating it starts it, linked to the current fiber, as with any Mercurial state machine. */
    public EveryLoop(final Runnable body) {
        running = mode(self -> {
            body.run();
            return self;
        });
    }

    @Override
    protected Mode init() {
        return running;
    }
}
