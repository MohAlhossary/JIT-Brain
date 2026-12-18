package org.firstinspires.ftc.teamcode.WIC;

import androidx.annotation.NonNull;

import com.qualcomm.robotcore.hardware.DcMotorEx;
import com.qualcomm.robotcore.hardware.DcMotorSimple;

import org.firstinspires.ftc.robotcore.external.Telemetry;
import org.firstinspires.ftc.robotcore.external.navigation.CurrentUnit;

import dev.frozenmilk.dairy.mercurial.ftc.Context;
import dev.frozenmilk.dairy.mercurial.processes.SwitchedStateMachine;

/**
 * Flywheel as a Mercurial 2 state machine.
 *
 * The spinning mode re-applies its power on every scheduler tick (the old AutoPath did the same by calling
 * setPower(1) every loop), so the flywheel recovers if something else zeroes it, e.g. a hub failsafe or
 * reset. The telemetry shows the commanded power, whether the motor is enabled, and its current draw,
 * to help find out why it was stopping.
 */
public class Flywheel extends SwitchedStateMachine {
    private final DcMotorSimple motor;
    // only set if the flywheel is a real motor (DcMotorSimple can also be a CRServo)
    private final DcMotorEx motorEx;

    private final Mode idle;

    private final Telemetry.Item powerTelemetry;
    private final Telemetry.Item enabledTelemetry;
    private final Telemetry.Item currentTelemetry;

    public Flywheel(Context ctx) {
        motor = ctx.hardwareMap().get(DcMotorSimple.class, "flywheel");
        motorEx = motor instanceof DcMotorEx ? (DcMotorEx) motor : null;

        powerTelemetry = ctx.telemetry().addData("Flywheel/Power", 0.0);
        enabledTelemetry = ctx.telemetry().addData("Flywheel/Motor enabled", "-");
        currentTelemetry = ctx.telemetry().addData("Flywheel/Current (A)", "-");

        idle = entranceMode(from -> {
            motor.setPower(0);
            powerTelemetry.setValue(0.0);
        });
    }

    @NonNull
    @Override
    protected Mode init() {
        return idle;
    }

    //
    // public api
    //

    public void spin(double power) {
        switchTo(spinMode(power));
    }

    public void idle() {
        switchTo(idle);
    }

    //
    // modes
    //

    private Mode spinMode(double power) {
        return mode(self -> {
            motor.setPower(power);
            powerTelemetry.setValue(motor.getPower());
            if (motorEx != null) {
                enabledTelemetry.setValue(motorEx.isMotorEnabled());
                currentTelemetry.setValue(motorEx.getCurrent(CurrentUnit.AMPS));
            }
            return self;
        });
    }
}
