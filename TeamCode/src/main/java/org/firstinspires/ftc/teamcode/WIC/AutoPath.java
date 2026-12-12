package org.firstinspires.ftc.teamcode.WIC;

import static com.pedropathing.api.Paths.*;

import com.pedropathing.api.Paths;

import com.pedropathing.api.PoseFactory;
import com.pedropathing.follower.Follower;
import com.pedropathing.math.Pose;
import com.pedropathing.paths.Path;
import com.pedropathing.ivy.Command;
import com.pedropathing.ivy.Scheduler;
import static com.pedropathing.ivy.Scheduler.schedule;
import static com.pedropathing.ivy.commands.Commands.*;
import static com.pedropathing.ivy.groups.Groups.sequential;
import static com.pedropathing.ivy.pedro.PedroCommands.follow;
import com.qualcomm.robotcore.eventloop.opmode.Autonomous;
import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.robotcore.hardware.DcMotor;
import com.qualcomm.robotcore.hardware.DcMotorSimple;
import com.qualcomm.robotcore.hardware.Servo;

import org.firstinspires.ftc.teamcode.pedro.Constants;

@Autonomous(name = "AutoPath", group = "Autonomous")
public class AutoPath extends LinearOpMode {

    private Follower follower;

    private final PoseFactory poseFactory = PoseFactory.degrees();

    private final Pose start = poseFactory.of(56, 8, 90);
    private final Pose path1 = poseFactory.of(61.9295, 111.4667, 90);
    private final Pose path1Control1 = poseFactory.of(50.4479, 59.6892, 0);
    private final Pose path1Control2 = poseFactory.of(104.312, 11.7089, 0);
    private final Pose path1Control3 = poseFactory.of(126.6403, 7.4234, 0);
    private final Pose path1Control4 = poseFactory.of(118.9658, 118.6532, 0);
    private final Pose path1Control5 = poseFactory.of(110.5462, 110.7762, 0);

//    private Command lightCommand = infinite(() -> );

    static final double COLOR_BLUE = 0.611;

    private Servo rgbIndicator = null;

    private boolean pathFinished = false;
    private DcMotorSimple motor;

    // Autonomous routine
    public Command autoRoutine() {
        return sequential(
                follow(follower, path1())
        );
    }

    @Override
    public void runOpMode() {
        Scheduler.reset();
        follower = Constants.create(hardwareMap);
        follower.setPose(start);
        follower.update();

        this.rgbIndicator = hardwareMap.get(Servo.class, "rgbIndicator");

        waitForStart();
        schedule(autoRoutine());

        while (opModeIsActive()) {
            follower.update();
            Scheduler.execute();

            motor = hardwareMap.get(DcMotorSimple.class, "flywheel");

            telemetry.addData("x", follower.pose().x());
            telemetry.addData("y", follower.pose().y());
            telemetry.addData("heading", follower.pose().heading());

            if (follower.currentPath() != null) {
                telemetry.addData("Current path distance remaining", follower.distanceToEndpoint());
                telemetry.addData("Path number", follower.pathIndex());
            }

            if (!follower.isBusy()) {
                pathFinished = true;
                telemetry.addLine();
                telemetry.addLine("path is done :D");
                rgbIndicator.setPosition(COLOR_BLUE);
                motor.setPower(1);
            }

            telemetry.update();
        }

//
//        while (opModeIsActive()) {
////            follower.update();
////            Scheduler.execute();
//            rgbIndicator.setPosition(COLOR_BLUE);
//            motor.setPower(1);
//        }
    }

    public Path path1() {
        return Paths.curve(start, path1Control1, path1Control2, path1Control3, path1Control4, path1Control5, path1).linear(start, path1);
    }
}
