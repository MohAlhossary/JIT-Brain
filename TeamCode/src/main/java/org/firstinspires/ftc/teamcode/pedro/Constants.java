package org.firstinspires.ftc.teamcode.pedro;

import com.pedropathing.algorithm.Foresight;
import com.pedropathing.algorithm.ForesightConfig;
import com.pedropathing.controllers.Controller;
import com.pedropathing.drivetrain.Drivetrain;
import com.pedropathing.follower.Follower;
import com.pedropathing.math.Matrix;
import com.pedropathing.math.Vector2D;
import com.pedropathing.revhub.drivetrains.Mecanum;
import com.pedropathing.revhub.drivetrains.MecanumConfig;
import com.pedropathing.revhub.localizers.PinpointConfig;
import com.pedropathing.revhub.localizers.PinpointLocalizer;
import com.qualcomm.hardware.gobilda.GoBildaPinpointDriver;
import com.qualcomm.robotcore.hardware.DcMotorSimple;
import com.qualcomm.robotcore.hardware.HardwareMap;

import org.firstinspires.ftc.robotcore.external.navigation.DistanceUnit;

import dev.frozenmilk.dairy.mercurial.pedro.MercurialFollower;
import dev.frozenmilk.dairy.mercurial.pedro.MercurialLocalizer;

public class Constants {
    public static Follower create(HardwareMap h) {
         return new Follower(
                 new PinpointLocalizer(h, localizerConfig),
                 new Mecanum(h, drivetrainConfig),
                 new Foresight(foresightConfig));
//        return null;
    }

    // Mercurial 2 splits the Pedro Follower into a follower (drivetrain + algorithm)
    // and a separate localizer that publishes MotionState events. Same tuned configs as above.
    public static MercurialFollower createMercurialFollower(HardwareMap h) {
        return new MercurialFollower(
                new Mecanum(h, drivetrainConfig),
                new Foresight(foresightConfig));
    }

    public static MercurialLocalizer createMercurialLocalizer(HardwareMap h) {
        return new MercurialLocalizer(new PinpointLocalizer(h, localizerConfig));
    }

    public static MecanumConfig drivetrainConfig = new MecanumConfig(c -> {
        c.frontLeftName.set("front left");
        c.frontRightName.set("front right");
        c.backLeftName.set("back left");
        c.backRightName.set("back right");
        c.frontLeftDirection.set(DcMotorSimple.Direction.REVERSE);
        c.frontRightDirection.set(DcMotorSimple.Direction.FORWARD);
        c.backLeftDirection.set(DcMotorSimple.Direction.REVERSE);
        c.backRightDirection.set(DcMotorSimple.Direction.FORWARD);
    });

    public static PinpointConfig localizerConfig = new PinpointConfig(c -> {
        c.name.set("pinpoint");
        c.podType.set(GoBildaPinpointDriver.GoBildaOdometryPods.goBILDA_4_BAR_POD);
        c.xPodOffset.set(-6.48911964236282);
        c.yPodOffset.set(-7.014423880990096);
        c.xPodDirection.set(GoBildaPinpointDriver.EncoderDirection.FORWARD);
        c.yPodDirection.set(GoBildaPinpointDriver.EncoderDirection.FORWARD);
        c.globalDistanceUnit.set(DistanceUnit.INCH);
        c.offsetUnits.set(DistanceUnit.INCH);
    });

    public static ForesightConfig foresightConfig = new ForesightConfig(
            c -> {
                Controller primaryTranslationalForward = Controller.proportional(0.2741102204184375);
                Controller secondaryTranslationalForward = Controller.proportional(0.10127640208462843);
                Controller primaryTranslationalLateral = Controller.proportional(0.3086407831760533);
                Controller secondaryTranslationalLateral = Controller.proportional(0.11403452234993745);

                c.forwardTranslational.set(Controller.piecewise(secondaryTranslationalForward).put(2.5, primaryTranslationalForward));
                c.strafeTranslational.set(Controller.piecewise(secondaryTranslationalLateral).put(2.5, primaryTranslationalLateral));

                c.coast.set(Controller.proportionalFeedforward(0.017241954121142242));
                c.brake.set(Controller.proportionalFeedforward(0.014655661002970905));

                c.headingFeedback.set(Controller.proportional(4.720209718064145));
                c.headingBrakeCoefficients.set(Vector2D.cartesian(0.04140524099063712, 0.010011308827142512));

                c.linearBrakeCoefficients.set(Matrix.diag(0.09957005557968339, 0.02494582621478119));
                c.quadraticBrakeCoefficients.set(Matrix.diag(6.662755051723171E-4, 0.0032176592388038815));

                c.maxAchievableForwardVelocity.set(58.881454463122054);
                c.maxAchievableStrafeVelocity.set(49.66372631197893);
                c.naturalForwardDeceleration.set(22.345177955559425);
                c.naturalStrafeDeceleration.set(28.32841656658387);
            }
    );
}