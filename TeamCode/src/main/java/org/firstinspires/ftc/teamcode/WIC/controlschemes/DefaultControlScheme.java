package org.firstinspires.ftc.teamcode.WIC.controlschemes;

import com.qualcomm.robotcore.hardware.Gamepad;

import org.firstinspires.ftc.teamcode.WIC.Settings;
import org.firstinspires.ftc.teamcode.WIC.brain.Midbrain;

/**
 * The default layout of the gamepad. It is a first proposal: change it to what the drivers like.
 * <table>
 *     <tr> <td>drive forward / sideways</td> <td>left stick</td> </tr>
 *     <tr> <td>turn</td>                     <td>right stick, left and right</td> </tr>
 *     <tr> <td>drive slowly</td>             <td>hold left trigger</td> </tr>
 *     <tr> <td>intake on / off</td>          <td>right bumper</td> </tr>
 *     <tr> <td>push pieces back out</td>     <td>hold left bumper</td> </tr>
 *     <tr> <td>shoot pollen</td>             <td>A / Cross</td> </tr>
 *     <tr> <td>shoot nectar</td>             <td>B / Circle</td> </tr>
 *     <tr> <td>drop pollen</td>              <td>X / Square</td> </tr>
 *     <tr> <td>drop nectar</td>              <td>Y / Triangle</td> </tr>
 *     <tr> <td>elevator up / down</td>       <td>D-pad up / down</td> </tr>
 *     <tr> <td>flywheel speed up / down</td> <td>D-pad right / left (steps through teleop.rpm-presets)</td> </tr>
 *     <tr> <td>stop everything</td>          <td>Back / Share</td> </tr>
 * </table>
 *
 * Settings (robot.properties): drive.forward-scale, drive.strafe-scale, drive.turn-scale,
 * drive.slow-scale, teleop.deadband, teleop.rpm-presets.
 */
public class DefaultControlScheme extends ControlScheme {
    private final double forwardScale;
    private final double strafeScale;
    private final double turnScale;
    private final double slowScale;
    private final double deadband;
    private final double[] rpmPresets;
    private int rpmIndex;

    private final Button intakeToggle = new Button();
    private final Button intakeReverse = new Button();
    private final Button shootPollen = new Button();
    private final Button shootNectar = new Button();
    private final Button dropPollen = new Button();
    private final Button dropNectar = new Button();
    private final Button elevatorUp = new Button();
    private final Button elevatorDown = new Button();
    private final Button faster = new Button();
    private final Button slower = new Button();
    private final Button stopAll = new Button();

    public DefaultControlScheme(Settings settings) {
        forwardScale = settings.number("drive.forward-scale");
        strafeScale = settings.number("drive.strafe-scale");
        turnScale = settings.number("drive.turn-scale");
        slowScale = settings.number("drive.slow-scale");
        deadband = settings.number("teleop.deadband");
        rpmPresets = settings.numbers("teleop.rpm-presets");
    }

    @Override
    public void control(Gamepad gamepad, Midbrain midbrain) {
        intakeToggle.update(gamepad.right_bumper);
        intakeReverse.update(gamepad.left_bumper);
        shootPollen.update(gamepad.a);
        shootNectar.update(gamepad.b);
        dropPollen.update(gamepad.x);
        dropNectar.update(gamepad.y);
        elevatorUp.update(gamepad.dpad_up);
        elevatorDown.update(gamepad.dpad_down);
        faster.update(gamepad.dpad_right);
        slower.update(gamepad.dpad_left);
        stopAll.update(gamepad.back);

        if (stopAll.justPressed()) {
            rpmIndex = 0;
            midbrain.stopEverything();
            return;
        }

        // Driving. A stick pushed forward reads negative, and so does a stick pushed left.
        double speed = gamepad.left_trigger > 0.5 ? slowScale : 1;
        midbrain.drive(
                -stick(gamepad.left_stick_y, deadband) * forwardScale * speed,
                -stick(gamepad.left_stick_x, deadband) * strafeScale * speed,
                -stick(gamepad.right_stick_x, deadband) * turnScale * speed);

        if (intakeToggle.justPressed()) midbrain.toggleIntake();
        if (intakeReverse.justPressed()) midbrain.reverseIntake(true);
        if (intakeReverse.justReleased()) midbrain.reverseIntake(false);

        if (shootPollen.justPressed()) midbrain.deliver(Midbrain.Delivery.SHOOT_POLLEN);
        if (shootNectar.justPressed()) midbrain.deliver(Midbrain.Delivery.SHOOT_NECTAR);
        if (dropPollen.justPressed()) midbrain.deliver(Midbrain.Delivery.DROP_POLLEN);
        if (dropNectar.justPressed()) midbrain.deliver(Midbrain.Delivery.DROP_NECTAR);

        // By hand, and only between game actions: they use the same mechanisms.
        if (!midbrain.isDelivering()) {
            if (elevatorUp.justPressed()) midbrain.raiseElevator();
            if (elevatorDown.justPressed()) midbrain.lowerElevator();
            if (rpmPresets.length > 0 && (faster.justPressed() || slower.justPressed())) {
                rpmIndex = Math.max(0, Math.min(rpmPresets.length - 1, rpmIndex + (faster.justPressed() ? 1 : -1)));
                midbrain.spinTo(rpmPresets[rpmIndex]);
            }
        }
    }
}
