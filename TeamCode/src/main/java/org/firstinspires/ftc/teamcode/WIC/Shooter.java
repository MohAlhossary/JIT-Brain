package org.firstinspires.ftc.teamcode.WIC;

import androidx.annotation.NonNull;

import com.qualcomm.robotcore.hardware.DcMotor;
import com.qualcomm.robotcore.hardware.DcMotorEx;
import com.qualcomm.robotcore.hardware.DcMotorSimple;

import org.firstinspires.ftc.robotcore.external.Telemetry;

import java.util.List;
import java.util.Locale;

import dev.frozenmilk.dairy.mercurial.ftc.Context;
import dev.frozenmilk.dairy.mercurial.processes.SwitchedStateMachine;
import io.github.wicrobotics.jitbrain.runtime.Clock;

/**
 * The shooter: flywheels on direct-drive motors. Grown from {@link Flywheel}, with speed control.
 *
 * {@link #spinTo} asks for a speed in RPM and {@link #atSpeed} tells when the wheels are there.
 * With shooter.encoders = true the motor controller holds the speed, using the motors' encoders.
 * With shooter.encoders = false the motors get a fixed power (rpm / shooter.max-rpm) and count as
 * "at speed" shooter.spin-up-seconds after they started.
 *
 * Settings (robot.properties): shooter.motors, shooter.encoders, shooter.ticks-per-rev,
 * shooter.max-rpm, shooter.tolerance-rpm, shooter.spin-up-seconds.
 */
public class Shooter extends SwitchedStateMachine {
    // how often the speed order is repeated to the motors, in seconds
    private static final double REPEAT = 0.25;

    private final List<Parts.Part<DcMotorEx>> motors;
    private final boolean encoders;
    private final double ticksPerRev;
    private final double maxRpm;
    private final double toleranceRpm;
    private final double spinUpSeconds;
    private final Clock clock;
    private final Telemetry.Item state;
    private final Mode idle;

    // what was last asked for; set at once, while the mode switch happens on the next loop
    private double targetRpm;
    private double targetSince;
    private boolean spinning;

    public Shooter(Context ctx) {
        this(Parts.of(ctx.hardwareMap()), ctx.telemetry(), Settings.load(), Clock.SYSTEM);
    }

    public Shooter(Parts.Source source, Telemetry telemetry, Settings settings, Clock clock) {
        motors = Parts.find(source, DcMotorEx.class, "motor", settings, "shooter.motors", telemetry);
        encoders = settings.flag("shooter.encoders");
        ticksPerRev = settings.number("shooter.ticks-per-rev");
        maxRpm = settings.number("shooter.max-rpm");
        toleranceRpm = settings.number("shooter.tolerance-rpm");
        spinUpSeconds = settings.number("shooter.spin-up-seconds");
        this.clock = clock;
        for (Parts.Part<DcMotorEx> motor : motors) {
            motor.device.setDirection(motor.reversed ? DcMotorSimple.Direction.REVERSE : DcMotorSimple.Direction.FORWARD);
            // a flywheel should coast down, not brake
            motor.device.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.FLOAT);
            motor.device.setMode(encoders ? DcMotor.RunMode.RUN_USING_ENCODER : DcMotor.RunMode.RUN_WITHOUT_ENCODER);
        }
        state = telemetry.addData("Shooter", "idle");
        idle = entranceMode(from -> {
            for (Parts.Part<DcMotorEx> motor : motors) motor.device.setPower(0);
            state.setValue("idle");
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

    /** Spin at a speed, in RPM of the wheel. 0 stops. */
    public void spinTo(double rpm) {
        if (rpm <= 0) {
            idle();
            return;
        }
        if (spinning && rpm == targetRpm) return;   // already asked for: keep the spin-up clock running
        targetRpm = rpm;
        targetSince = clock.seconds();
        spinning = true;
        switchTo(speedMode(rpm));
    }

    /** Spin at a fixed motor power, -1 to 1, without speed control. 0 stops. */
    public void spin(double power) {
        if (power == 0) {
            idle();
            return;
        }
        targetRpm = 0;
        spinning = true;
        switchTo(mode(self -> {
            // applied on every loop, so the flywheel recovers if something else zeroes it
            for (Parts.Part<DcMotorEx> motor : motors) motor.device.setPower(power);
            state.setValue(String.format(Locale.US, "power %.2f", power));
            return self;
        }));
    }

    public void idle() {
        targetRpm = 0;
        spinning = false;
        switchTo(idle);
    }

    /** True once the wheels have reached the speed {@link #spinTo} asked for. */
    public boolean atSpeed() {
        if (targetRpm <= 0) return false;
        if (!encoders || motors.isEmpty()) return clock.seconds() - targetSince >= spinUpSeconds;
        for (Parts.Part<DcMotorEx> motor : motors) {
            if (Math.abs(rpmOf(motor.device) - targetRpm) > toleranceRpm) return false;
        }
        return true;
    }

    public boolean isSpinning() {
        return spinning;
    }

    /** The speed asked for, or 0. */
    public double targetRpm() {
        return targetRpm;
    }

    /** The measured speed (average of the motors); 0 without encoders. */
    public double rpm() {
        if (!encoders || motors.isEmpty()) return 0;
        double sum = 0;
        for (Parts.Part<DcMotorEx> motor : motors) sum += rpmOf(motor.device);
        return sum / motors.size();
    }

    //
    // modes
    //

    private Mode speedMode(double rpm) {
        final double[] lastSent = {Double.NEGATIVE_INFINITY};
        return mode(self -> {
            double now = clock.seconds();
            if (now - lastSent[0] >= REPEAT) {
                lastSent[0] = now;
                for (Parts.Part<DcMotorEx> motor : motors) {
                    if (encoders) motor.device.setVelocity(rpm * ticksPerRev / 60);   // encoder ticks per second
                    else motor.device.setPower(Math.min(1, rpm / maxRpm));
                }
            }
            state.setValue(encoders
                    ? String.format(Locale.US, "%.0f of %.0f rpm%s", rpm(), rpm, atSpeed() ? " (ready)" : "")
                    : String.format(Locale.US, "%.0f rpm asked%s", rpm, atSpeed() ? " (ready)" : ""));
            return self;
        });
    }

    private double rpmOf(DcMotorEx motor) {
        return motor.getVelocity() * 60 / ticksPerRev;
    }
}
