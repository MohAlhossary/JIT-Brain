package example;

import io.github.wicrobotics.jitbrain.runtime.Clock;

/** A simulated flywheel that takes one second to reach any speed. */
public class Shooter {
    public static double spinUpSeconds = 1.0;
    private final Clock clock;
    public double rpm;
    private double since;
    public boolean jammed;

    public Shooter(Clock clock) {
        this.clock = clock;
    }

    public void spinTo(double rpm) {
        this.rpm = rpm;
        this.since = clock.seconds();
    }

    public boolean atSpeed() {
        return rpm > 0 && clock.seconds() - since >= spinUpSeconds;
    }

    public boolean isJammed() {
        return jammed;
    }

    public void idle() {
        rpm = 0;
    }
}
