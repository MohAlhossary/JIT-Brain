package sample;

import static dev.frozenmilk.dairy.mercurial.continuations.Continuations.exec;

import dev.frozenmilk.dairy.mercurial.continuations.Continuation;
import dev.frozenmilk.dairy.mercurial.ftc.Context;
import io.github.wicrobotics.jitbrain.runtime.Action;

public class Midbrain {
    public Midbrain(Context ctx) {
    }

    /** Returns an Action. */
    public Action shootPollen(int count) {
        return null;
    }

    public void stopShooting() {
    }

    /** Returns nothing. */
    public void dropPollen() {
    }

    /** Returns Mercurial code. */
    public Continuation.Builder<?> wave(String how, boolean twice) {
        return exec(() -> {
        });
    }
}
