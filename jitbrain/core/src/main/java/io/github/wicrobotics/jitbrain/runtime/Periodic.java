package io.github.wicrobotics.jitbrain.runtime;

/**
 * A device that has work to do on every loop: read a sensor, run a control loop, feed a follower.
 *
 * Only the plain-loop backend ({@link LoopBackend}) calls it, once per loop, before the steps are
 * moved on. On Mercurial a device is a process of its own and does not need this.
 */
public interface Periodic {
    void update();
}
