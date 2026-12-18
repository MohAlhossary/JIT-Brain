package org.firstinspires.ftc.teamcode.WIC;

import com.qualcomm.robotcore.hardware.Servo;

import org.firstinspires.ftc.robotcore.external.Telemetry;

import java.util.List;

import dev.frozenmilk.dairy.mercurial.ftc.Context;
import io.github.wicrobotics.jitbrain.runtime.Clock;

/**
 * The sorter: servos that choose which kind of game piece goes out next, pollen or nectar.
 *
 * A servo holds its position by itself, so this class has no loop of its own: it sets the position
 * once and remembers when the servo will have arrived (sorter.settle-seconds later).
 * The servos do not move at INIT, only when first told to.
 *
 * Settings (robot.properties): sorter.servos, sorter.pollen, sorter.nectar, sorter.rest,
 * sorter.settle-seconds. A servo listed with a minus mirrors the position (1 - position).
 */
public class Sorter {
    public static final int REST = 0;
    public static final int POLLEN = 1;
    public static final int NECTAR = 2;

    private final List<Parts.Part<Servo>> servos;
    private final double[] positions;
    private final double settleSeconds;
    private final Clock clock;
    private final Telemetry.Item state;

    private int selected = -1;   // nothing chosen yet
    private double settledAt;

    public Sorter(Context ctx) {
        this(Parts.of(ctx.hardwareMap()), ctx.telemetry(), Settings.load(), Clock.SYSTEM);
    }

    public Sorter(Parts.Source source, Telemetry telemetry, Settings settings, Clock clock) {
        servos = Parts.find(source, Servo.class, "servo", settings, "sorter.servos", telemetry);
        positions = new double[]{settings.number("sorter.rest"), settings.number("sorter.pollen"), settings.number("sorter.nectar")};
        settleSeconds = settings.number("sorter.settle-seconds");
        this.clock = clock;
        state = telemetry.addData("Sorter", "-");
    }

    /** @param kind {@link #REST}, {@link #POLLEN} or {@link #NECTAR} */
    public void select(int kind) {
        if (kind < REST || kind > NECTAR) {
            throw new IllegalArgumentException("the sorter knows 0 (rest), 1 (pollen) and 2 (nectar), not " + kind);
        }
        if (kind == selected) return;
        selected = kind;
        settledAt = clock.seconds() + settleSeconds;
        for (Parts.Part<Servo> servo : servos) {
            servo.device.setPosition(servo.reversed ? 1 - positions[kind] : positions[kind]);
        }
        state.setValue(name(kind));
    }

    public void pollen() {
        select(POLLEN);
    }

    public void nectar() {
        select(NECTAR);
    }

    public void rest() {
        select(REST);
    }

    /** True once the servos have had time to reach the chosen position. */
    public boolean isSettled() {
        return clock.seconds() >= settledAt;
    }

    public int selected() {
        return selected;
    }

    public static String name(int kind) {
        return kind == POLLEN ? "pollen" : kind == NECTAR ? "nectar" : "rest";
    }
}
