package org.firstinspires.ftc.teamcode.WIC.brain;

import com.qualcomm.robotcore.hardware.Gamepad;

import org.firstinspires.ftc.robotcore.external.Telemetry;
import org.firstinspires.ftc.teamcode.WIC.Settings;
import org.firstinspires.ftc.teamcode.WIC.controlschemes.ControlScheme;
import org.firstinspires.ftc.teamcode.WIC.controlschemes.DefaultControlScheme;

import dev.frozenmilk.dairy.mercurial.ftc.MercurialFTC;
import dev.frozenmilk.dairy.mercurial.ftc.MercurialFTC.RegisterableProgram;
import io.github.wicrobotics.jitbrain.mercurial.EveryLoop;

/**
 * TeleOp. The layers are those of the DECODE code: the Cortex reads the gamepad and hands it to
 * a {@link ControlScheme}, which decides; the {@link Midbrain} carries the decisions out.
 *
 * An autonomous script can hand over to this program by itself: write "then: TeleOp" in the script.
 */
public final class Cortex {
    private Cortex() {
    }

    public static final RegisterableProgram cortex = MercurialFTC.teleop(ctx -> {
        // ---- init: build the robot ----
        Settings settings = Settings.load();

        Midbrain midbrain = new Midbrain(ctx);
        ControlScheme scheme = new DefaultControlScheme(settings);
        Gamepad gamepad = settings.number("teleop.gamepad") == 2 ? ctx.gamepad2() : ctx.gamepad1();
        Telemetry.Item action = ctx.telemetry().addData("Game action", "-");

        // ---- every loop, from PLAY to STOP ----
        new EveryLoop(() -> {
            if (!ctx.inLoop()) return;
            scheme.control(gamepad, midbrain);
            midbrain.update();
            action.setValue(midbrain.status());
        });

        // run the scheduler until the OpMode is stopped
        ctx.dropToScheduler();
        return null;
    }).withName("TeleOp").withGroup("BIOBUZZ");
}
