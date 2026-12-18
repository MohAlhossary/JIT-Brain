package org.firstinspires.ftc.teamcode.WIC.controlschemes;

import com.qualcomm.robotcore.hardware.Gamepad;

import org.firstinspires.ftc.teamcode.WIC.brain.Midbrain;

/**
 * Decides what the robot does from what the driver's hands do. One subclass per layout of the
 * gamepad; {@link org.firstinspires.ftc.teamcode.WIC.brain.Cortex} calls {@link #control} once per loop.
 */
public abstract class ControlScheme {
    /**
     * @param gamepad  the driver's gamepad
     * @param midbrain for controlling the robot
     */
    public abstract void control(Gamepad gamepad, Midbrain midbrain);

    /**
     * Remembers a button from one loop to the next, to tell "was just pressed" from "is held".
     */
    protected static final class Button {
        private boolean wasDown;
        private boolean pressed;
        private boolean released;

        /** Call once per loop with the button's state. */
        public void update(boolean down) {
            pressed = down && !wasDown;
            released = !down && wasDown;
            wasDown = down;
        }

        /** True for one loop, when the button goes down. */
        public boolean justPressed() {
            return pressed;
        }

        /** True for one loop, when the button comes up. */
        public boolean justReleased() {
            return released;
        }

        public boolean isDown() {
            return wasDown;
        }
    }

    /** A stick value with the small wobble around the centre removed. */
    protected static double stick(double value, double deadband) {
        if (Math.abs(value) <= deadband) return 0;
        return (value - Math.signum(value) * deadband) / (1 - deadband);
    }
}
