package org.firstinspires.ftc.teamcode.WIC.brain;

import com.qualcomm.robotcore.util.RobotLog;

import org.firstinspires.ftc.teamcode.WIC.Drivetrain;
import org.firstinspires.ftc.teamcode.WIC.Elevator;
import org.firstinspires.ftc.teamcode.WIC.Intake;
import org.firstinspires.ftc.teamcode.WIC.Settings;
import org.firstinspires.ftc.teamcode.WIC.Shooter;
import org.firstinspires.ftc.teamcode.WIC.Sorter;

import dev.frozenmilk.dairy.mercurial.ftc.Context;
import io.github.wicrobotics.jitbrain.routine.Routine;
import io.github.wicrobotics.jitbrain.runtime.Action;
import io.github.wicrobotics.jitbrain.runtime.Clock;
import io.github.wicrobotics.jitbrain.runtime.PlanRun;

/**
 * The layer between "what to do" and the mechanisms. Autonomous scripts and the TeleOp control
 * scheme both talk to the robot through this class, as in the DECODE code.
 *
 * It provides the four game actions: shoot pollen, shoot nectar, drop pollen and drop nectar.
 * Each is a short sequence across the sorter, the shooter and the elevator, written with the
 * JIT Brain {@link Routine} API, so it runs on the same engine as an autonomous script.
 *
 * ASSUMPTION, to be checked against the real robot: all four actions send pieces out the same
 * way and differ only in which kind the sorter selects and how fast the flywheels turn.
 *   1. the sorter turns to the kind (pollen or nectar) while the flywheels spin up;
 *   2. for each piece: the elevator goes up (the piece reaches the flywheels), pauses, comes down.
 * "Drop" is the same with slow flywheels, or with drop.via = intake it runs the intake backwards
 * instead. Every number is a setting in robot.properties; if the robot works differently, the
 * method {@link #deliver(String, int, int)} is the one place to change.
 */
public class Midbrain {
    /** The game actions, for the TeleOp control scheme. */
    public enum Delivery {
        SHOOT_POLLEN("shoot", Sorter.POLLEN),
        SHOOT_NECTAR("shoot", Sorter.NECTAR),
        DROP_POLLEN("drop", Sorter.POLLEN),
        DROP_NECTAR("drop", Sorter.NECTAR);

        final String how;
        final int kind;

        Delivery(String how, int kind) {
            this.how = how;
            this.kind = kind;
        }
    }

    private final Drivetrain drivetrain;   // null when a script drives the robot itself
    private final Intake intake;
    private final Elevator elevator;
    private final Sorter sorter;
    private final Shooter shooter;
    private final Settings settings;
    private final Clock clock;
    private final PlanRun.Log log;

    // TeleOp only: the game action started from a button, until it finishes
    private Action current;
    private String currentName = "-";
    private String lastMessage = "-";

    /** For TeleOp: builds the whole robot. */
    public Midbrain(Context ctx) {
        this(new Drivetrain(ctx), new Intake(ctx), new Elevator(ctx), new Sorter(ctx), new Shooter(ctx));
    }

    /** For autonomous scripts: mapping.xml lists the mechanisms, JIT Brain passes them in. */
    public Midbrain(Intake intake, Elevator elevator, Sorter sorter, Shooter shooter) {
        this(null, intake, elevator, sorter, shooter);
    }

    public Midbrain(Drivetrain drivetrain, Intake intake, Elevator elevator, Sorter sorter, Shooter shooter) {
        this(drivetrain, intake, elevator, sorter, shooter, Settings.load(), Clock.SYSTEM, null);
    }

    /** For tests: nothing is read from the robot. */
    Midbrain(Drivetrain drivetrain, Intake intake, Elevator elevator, Sorter sorter, Shooter shooter,
             Settings settings, Clock clock, PlanRun.Log log) {
        this.drivetrain = drivetrain;
        this.intake = intake;
        this.elevator = elevator;
        this.sorter = sorter;
        this.shooter = shooter;
        this.settings = settings;
        this.clock = clock;
        this.log = log != null ? log : text -> {
            lastMessage = text;
            RobotLog.ii("Midbrain", text);
        };
    }

    //
    // game actions: the words mapping.xml gives to scripts
    //

    public Action shootPollen(int count) {
        return deliver("shoot", Sorter.POLLEN, count);
    }

    public Action shootNectar(int count) {
        return deliver("shoot", Sorter.NECTAR, count);
    }

    public Action dropPollen(int count) {
        return deliver("drop", Sorter.POLLEN, count);
    }

    public Action dropNectar(int count) {
        return deliver("drop", Sorter.NECTAR, count);
    }

    /** Stops a delivery where it is: flywheels off, elevator and intake stopped. */
    public void stopDelivering() {
        shooter.idle();
        elevator.stop();
        intake.off();
    }

    /**
     * Starts sending {@code count} pieces out and returns the running sequence.
     *
     * @param how  "shoot" or "drop": which group of settings to use
     * @param kind {@link Sorter#POLLEN} or {@link Sorter#NECTAR}
     */
    Action deliver(String how, final int kind, int count) {
        String name = how + "-" + Sorter.name(kind);
        final double rpm = settings.number(how + "." + Sorter.name(kind) + ".rpm");
        boolean viaIntake = settings.text(how + ".via").equalsIgnoreCase("intake");
        double spinUpMax = settings.number("deliver.spin-up-max-seconds");
        double pause = settings.number("deliver.pause-seconds");
        final boolean keepSpinning = settings.flag("deliver.keep-spinning");

        Routine routine = new Routine(name, null);

        // 1. choose the kind and get the flywheels up to speed, both at once
        routine.together();
        routine.command("sort", "sorter").does(() -> sorter.select(kind)).doneWhen(sorter::isSettled);
        if (!viaIntake && rpm > 0) {
            // if the wheels never quite get there, shoot anyway after spinUpMax seconds
            routine.command("spin-up", "shooter").does(() -> shooter.spinTo(rpm)).doneWhen(shooter::atSpeed).runAtMost(spinUpMax);
        }
        routine.end();

        // 2. send the pieces out, one at a time
        if (viaIntake) {
            routine.command("push-out", "intake").does(intake::out);
            routine.waitFor(count * settings.number("drop.seconds-each"));
            routine.command("intake-off", "intake").does(intake::off);
        } else {
            for (int piece = 0; piece < count; piece++) {
                if (piece > 0 && rpm > 0) {
                    // the last piece slowed the wheels: let them recover
                    routine.command("recover", "shooter").does(() -> { }).doneWhen(shooter::atSpeed).runAtMost(spinUpMax);
                }
                routine.command("raise", "elevator").does(elevator::raise).doneWhen(elevator::isSettled).cancel(elevator::stop);
                if (pause > 0) routine.waitFor(pause);
                routine.command("lower", "elevator").does(elevator::lower).doneWhen(elevator::isSettled).cancel(elevator::stop);
            }
        }

        final Action sequence = routine.action(clock, text -> log.message(name + ": " + text));
        return new Action() {
            private boolean finished;

            @Override
            public boolean isDone() {
                if (finished) return true;
                if (!sequence.isDone()) return false;
                finished = true;
                if (!keepSpinning) shooter.idle();
                return true;
            }

            @Override
            public void cancel() {
                if (finished) return;
                finished = true;
                sequence.cancel();
                stopDelivering();
            }
        };
    }

    //
    // TeleOp: called by the control scheme
    //

    /** Robot-centric driving. Each value is -1 to 1: forward, to the left, turning left. */
    public void drive(double forward, double left, double turnLeft) {
        if (drivetrain != null) drivetrain.drive(forward, left, turnLeft);
    }

    /** Start a game action from a button, in place of the one still running. */
    public void deliver(Delivery what) {
        cancel();
        current = deliver(what.how, what.kind, 1);
        currentName = what.how + " " + Sorter.name(what.kind);
    }

    /** Call once per loop: moves the running game action on. */
    public void update() {
        if (current != null && current.isDone()) {
            current = null;
            currentName = "-";
        }
    }

    /** Stop the running game action, if there is one. */
    public void cancel() {
        if (current != null) {
            current.cancel();
            current = null;
            currentName = "-";
        }
    }

    public boolean isDelivering() {
        return current != null;
    }

    public void toggleIntake() {
        if (intake.isPullingIn()) intake.off();
        else intake.in();
    }

    /** Push pieces back out while {@code pushing} is true. */
    public void reverseIntake(boolean pushing) {
        if (pushing) intake.out();
        else if (intake.isRunning() && !intake.isPullingIn()) intake.off();
    }

    /** Flywheel speed chosen by hand; 0 stops them. */
    public void spinTo(double rpm) {
        shooter.spinTo(rpm);
    }

    public void raiseElevator() {
        elevator.raise();
    }

    public void lowerElevator() {
        elevator.lower();
    }

    /** Everything off, drive included. */
    public void stopEverything() {
        cancel();
        stopDelivering();
        if (drivetrain != null) drivetrain.idle();
    }

    /** One line for the Driver Station. */
    public String status() {
        return currentName + (lastMessage.equals("-") ? "" : " | " + lastMessage);
    }
}
