package io.github.wicrobotics.jitbrain.runtime;

/** A source of time. Tests supply a fake one; a robot supplies the real one. */
public interface Clock {
    /** Seconds since some fixed moment. Only differences matter. */
    double seconds();

    /** The real clock. */
    Clock SYSTEM = new Clock() {
        @Override
        public double seconds() {
            return System.nanoTime() / 1e9;
        }
    };
}
