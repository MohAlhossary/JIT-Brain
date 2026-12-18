package org.firstinspires.ftc.teamcode.WIC;

import static dev.frozenmilk.dairy.mercurial.continuations.Continuations.exec;
import static dev.frozenmilk.dairy.mercurial.continuations.Continuations.sequence;
import static dev.frozenmilk.dairy.mercurial.continuations.Continuations.waitUntil;

import com.pedropathing.api.Paths;
import com.pedropathing.api.PoseFactory;
import com.pedropathing.math.Pose;
import com.pedropathing.paths.Path;
import com.qualcomm.robotcore.hardware.Servo;

import org.firstinspires.ftc.robotcore.external.Telemetry;
import org.firstinspires.ftc.teamcode.pedro.Constants;

import dev.frozenmilk.dairy.mercurial.ftc.MercurialFTC;
import dev.frozenmilk.dairy.mercurial.ftc.MercurialFTC.RegisterableProgram;
import dev.frozenmilk.dairy.mercurial.pedro.MercurialLocalizer;
import dev.frozenmilk.dairy.mercurial.processes.EventManager;
import dev.frozenmilk.dairy.mercurial.processes.EventManager.EventHandled;

/**
 * Mercurial 2 version of {@link AutoPath}.
 * There is no @Autonomous annotation: Mercurial finds the public static RegisterableProgram field
 * below at boot and registers it on the Driver Station as "AutoPathMerc".
 */
@SuppressWarnings("unused")
public class AutoPathMerc {
    private static final PoseFactory poseFactory = PoseFactory.degrees();

    private static final Pose start = poseFactory.of(56, 8, 90);
    private static final Pose path1 = poseFactory.of(61.9295, 111.4667, 90);
    private static final Pose path1Control1 = poseFactory.of(50.4479, 59.6892, 0);
    private static final Pose path1Control2 = poseFactory.of(104.312, 11.7089, 0);
    private static final Pose path1Control3 = poseFactory.of(126.6403, 7.4234, 0);
    private static final Pose path1Control4 = poseFactory.of(118.9658, 118.6532, 0);
    private static final Pose path1Control5 = poseFactory.of(110.5462, 110.7762, 0);

    static final double COLOR_BLUE = 0.611;

    private static Path path1() {
        return Paths.curve(start, path1Control1, path1Control2, path1Control3, path1Control4, path1Control5, path1).linear(start, path1);
    }

    public static final RegisterableProgram autoPathMerc = MercurialFTC.autonomous(ctx -> {
        // ---- init: build the robot ----
        MercurialLocalizer localizer = Constants.createMercurialLocalizer(ctx.hardwareMap());
        localizer.setPose(start);

        Drivetrain drivetrain = new Drivetrain(ctx);
        // every localizer update is forwarded to the drivetrain (replaces follower.update())
        localizer.addHandler(EventManager.forwardTo(drivetrain, drivetrain::sendMotionState));

        Servo rgbIndicator = ctx.hardwareMap().get(Servo.class, "rgbIndicator");
        Flywheel flywheel = new Flywheel(ctx);

        // Mercurial doesn't auto-clear telemetry: create items once, update their values
        Telemetry.Item x = ctx.telemetry().addData("x", 0.0);
        Telemetry.Item y = ctx.telemetry().addData("y", 0.0);
        Telemetry.Item heading = ctx.telemetry().addData("heading", 0.0);
        Telemetry.Item status = ctx.telemetry().addData("status", "waiting for start");
        localizer.addHandler(event -> {
            x.setValue(event.pose().x());
            y.setValue(event.pose().y());
            heading.setValue(event.pose().heading());
            return EventHandled.ok();
        });

        // ---- the routine ----
        sequence(
                waitUntil(ctx::inLoop),                       // wait for PLAY
                exec(() -> status.setValue("following path1")),
                drivetrain.followPathSync(path1(), true),     // finishes when the path is done
                exec(() -> {
                    status.setValue("path is done :D");
                    rgbIndicator.setPosition(COLOR_BLUE);
                    flywheel.spin(1);   // keeps re-applying power 1 every tick until idle()
                })
        ).spawnable().spawnLink();

        // run the scheduler until the OpMode is stopped
        ctx.dropToScheduler();

        // no follow-on program (could return a teleop here to auto-transition with the final pose)
        return null;
    }).withName("AutoPathMerc").withGroup("Autonomous");
}
