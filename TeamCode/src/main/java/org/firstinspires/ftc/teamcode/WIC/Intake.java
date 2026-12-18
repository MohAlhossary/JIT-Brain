package org.firstinspires.ftc.teamcode.WIC;

import androidx.annotation.NonNull;

import com.qualcomm.robotcore.hardware.DcMotorSimple;

import org.firstinspires.ftc.robotcore.external.Telemetry;

import java.util.List;

import dev.frozenmilk.dairy.mercurial.ftc.Context;
import dev.frozenmilk.dairy.mercurial.processes.SwitchedStateMachine;

/**
 * The intake: two motors that pull game pieces in, or push them back out.
 *
 * Settings (robot.properties): intake.motors, intake.power.
 */
public class Intake extends SwitchedStateMachine {
    private final List<Parts.Part<DcMotorSimple>> motors;
    private final double power;
    private final Telemetry.Item state;
    private final Mode off;

    // what was last asked for; set at once, while the mode switch happens on the next loop
    private double commanded;

    public Intake(Context ctx) {
        this(Parts.of(ctx.hardwareMap()), ctx.telemetry(), Settings.load());
    }

    public Intake(Parts.Source source, Telemetry telemetry, Settings settings) {
        motors = Parts.find(source, DcMotorSimple.class, "motor", settings, "intake.motors", telemetry);
        for (Parts.Part<DcMotorSimple> motor : motors) {
            motor.device.setDirection(motor.reversed ? DcMotorSimple.Direction.REVERSE : DcMotorSimple.Direction.FORWARD);
        }
        power = settings.number("intake.power");
        state = telemetry.addData("Intake", "off");
        off = entranceMode(from -> {
            apply(0);
            state.setValue("off");
        });
    }

    @NonNull
    @Override
    protected Mode init() {
        return off;
    }

    //
    // public api
    //

    /** Pull pieces in. */
    public void in() {
        run(1);
    }

    /** Push pieces back out. */
    public void out() {
        run(-1);
    }

    public void off() {
        commanded = 0;
        switchTo(off);
    }

    /** @param amount 1 = in at the set power, -1 = out, 0 = off; anything between scales it */
    public void run(double amount) {
        if (amount == 0) {
            off();
            return;
        }
        commanded = amount;
        switchTo(runMode(amount * power));
    }

    public boolean isRunning() {
        return commanded != 0;
    }

    public boolean isPullingIn() {
        return commanded > 0;
    }

    //
    // modes
    //

    private Mode runMode(double motorPower) {
        return mode(self -> {
            // applied on every loop, so the intake recovers if something else zeroes the motors
            apply(motorPower);
            state.setValue(motorPower > 0 ? "in" : "out");
            return self;
        });
    }

    private void apply(double motorPower) {
        for (Parts.Part<DcMotorSimple> motor : motors) motor.device.setPower(motorPower);
    }
}
