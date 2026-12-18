package example;

import io.github.wicrobotics.jitbrain.runtime.Action;
import io.github.wicrobotics.jitbrain.runtime.Clock;

/** Simulated game actions. A device may ask for other devices in its constructor: here, the shooter. */
public class Midbrain {
    public static double secondsPerShot = 0.5;
    private final Clock clock;
    public final Shooter shooter;
    public int shots;
    public int drops;
    public boolean stoppedShooting;

    public Midbrain(Clock clock, Shooter shooter) {
        this.clock = clock;
        this.shooter = shooter;
    }

    /** A command that takes time returns an Action. */
    public Action shootPollen(final int count) {
        final double began = clock.seconds();
        final int before = shots;
        return new Action() {
            @Override
            public boolean isDone() {
                shots = before + (int) Math.min(count, Math.floor((clock.seconds() - began) / secondsPerShot + 1e-9));
                return shots - before >= count;
            }

            @Override
            public void cancel() {
            }
        };
    }

    public void stopShooting() {
        stoppedShooting = true;
    }

    /** A command that is finished at once returns nothing. */
    public void dropPollen() {
        drops++;
    }
}
