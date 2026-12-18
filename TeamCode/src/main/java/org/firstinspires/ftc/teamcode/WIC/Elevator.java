package org.firstinspires.ftc.teamcode.WIC;

import androidx.annotation.NonNull;

import com.qualcomm.robotcore.hardware.CRServo;
import com.qualcomm.robotcore.hardware.DcMotorSimple;

import org.firstinspires.ftc.robotcore.external.Telemetry;

import java.util.List;

import dev.frozenmilk.dairy.mercurial.ftc.Context;
import dev.frozenmilk.dairy.mercurial.processes.SwitchedStateMachine;
import io.github.wicrobotics.jitbrain.runtime.Clock;

/**
 * The elevator: slides driven by continuous-rotation servos.
 *
 * Continuous servos report no position, so moves are timed: "raise" runs the servos upward for
 * elevator.up-seconds, "lower" runs them downward for elevator.down-seconds. Set those two times
 * a little longer than the slide really takes. The elevator is taken to be down at INIT.
 *
 * Settings (robot.properties): elevator.servos, elevator.power, elevator.up-seconds,
 * elevator.down-seconds, elevator.hold-power.
 */
public class Elevator extends SwitchedStateMachine {
    private final List<Parts.Part<CRServo>> servos;
    private final double power;
    private final double upSeconds;
    private final double downSeconds;
    private final double holdPower;
    private final Clock clock;
    private final Telemetry.Item state;
    private final Mode resting;

    // Where the elevator is, or is heading. Set at once when a move is asked for.
    private boolean up;
    // False after a move was stopped half way, or after moving by hand: the next move runs in full.
    private boolean known = true;
    private double busyUntil;

    public Elevator(Context ctx) {
        this(Parts.of(ctx.hardwareMap()), ctx.telemetry(), Settings.load(), Clock.SYSTEM);
    }

    public Elevator(Parts.Source source, Telemetry telemetry, Settings settings, Clock clock) {
        servos = Parts.find(source, CRServo.class, "continuous servo", settings, "elevator.servos", telemetry);
        for (Parts.Part<CRServo> servo : servos) {
            servo.device.setDirection(servo.reversed ? DcMotorSimple.Direction.REVERSE : DcMotorSimple.Direction.FORWARD);
        }
        power = settings.number("elevator.power");
        upSeconds = settings.number("elevator.up-seconds");
        downSeconds = settings.number("elevator.down-seconds");
        holdPower = settings.number("elevator.hold-power");
        this.clock = clock;
        state = telemetry.addData("Elevator", "down");
        resting = mode(self -> {
            // holding up may need a little power against gravity; down needs none
            apply(up && known ? holdPower : 0);
            state.setValue(!known ? "stopped" : up ? "up" : "down");
            return self;
        });
    }

    @NonNull
    @Override
    protected Mode init() {
        return resting;
    }

    //
    // public api
    //

    public void raise() {
        move(true);
    }

    public void lower() {
        move(false);
    }

    /** Stop where it is. */
    public void stop() {
        if (isBusy()) known = false;
        busyUntil = 0;
        switchTo(resting);
    }

    /** Move by hand until stop(): 1 = up at the set power, -1 = down. */
    public void jog(double amount) {
        if (amount == 0) {
            stop();
            return;
        }
        known = false;
        up = amount > 0;
        busyUntil = 0;
        switchTo(mode(self -> {
            apply(amount * power);
            state.setValue(amount > 0 ? "up (by hand)" : "down (by hand)");
            return self;
        }));
    }

    /** True while a raise or lower is still running. */
    public boolean isBusy() {
        return clock.seconds() < busyUntil;
    }

    public boolean isSettled() {
        return !isBusy();
    }

    public boolean isUp() {
        return known && up && !isBusy();
    }

    public boolean isDown() {
        return known && !up && !isBusy();
    }

    //
    // modes
    //

    private void move(boolean wantUp) {
        if (known && up == wantUp) return;   // already there, or already on the way
        up = wantUp;
        known = true;
        final double until = clock.seconds() + (wantUp ? upSeconds : downSeconds);
        busyUntil = until;
        final double servoPower = wantUp ? power : -power;
        switchTo(mode(self -> {
            if (clock.seconds() >= until) return resting;
            apply(servoPower);
            state.setValue(wantUp ? "going up" : "going down");
            return self;
        }));
    }

    private void apply(double servoPower) {
        for (Parts.Part<CRServo> servo : servos) servo.device.setPower(servoPower);
    }
}
