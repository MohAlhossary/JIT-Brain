package org.firstinspires.ftc.teamcode.WIC;

import com.qualcomm.robotcore.hardware.Servo;
import dev.frozenmilk.dairy.mercurial.ftc.MercurialFTC;
import io.github.wicrobotics.jitbrain.geometry.Pose;
import io.github.wicrobotics.jitbrain.mercurial.MercurialBackend;
import io.github.wicrobotics.jitbrain.plan.HeadingSpec;
import io.github.wicrobotics.jitbrain.routine.Routine;
import org.firstinspires.ftc.teamcode.WIC.brain.Midbrain;
import static io.github.wicrobotics.jitbrain.routine.Routine.at;
import static io.github.wicrobotics.jitbrain.routine.Routine.points;

/**
 * "AutoPath Script" as Java: written by JIT Brain from auto-path.yaml and mapping.xml.
 *
 * This file does what the script does, on the same engine, but reads nothing at INIT: no script,
 * no mapping file, no reflection. Edit it freely; running "jitbrain emit" again overwrites it.
 *
 * Written on two assumptions the emitter cannot check. If the file does not compile, look there:
 *  - each device class is created with one argument, the Mercurial Context;
 *  - a "string" parameter in the mapping file is a String in the method.
 */
public class AutoPathScript {
    public static final MercurialFTC.RegisterableProgram autoPathScript = MercurialFTC.autonomous(ctx -> {
        // ---- devices (from mapping.xml) ----
        Drivetrain drive = new Drivetrain(ctx);
        Intake intake = new Intake(ctx);
        Elevator elevator = new Elevator(ctx);
        Sorter sorter = new Sorter(ctx);
        Shooter shooter = new Shooter(ctx);
        Midbrain midbrain = new Midbrain(intake, elevator, sorter, shooter);
        Servo rgb = ctx.hardwareMap().get(Servo.class, "rgbIndicator");

        Routine routine = new Routine("AutoPath Script", new Pose(56.0, 8.0, 90.0));

        // ---- paths: x and y in inches, headings in degrees ----
        routine.path("path-1", at(56.0, 8.0), at(61.9295, 111.4667),
                points(50.4479, 59.6892,  104.312, 11.7089,  126.6403, 7.4234,  118.9658, 118.6532,  110.5462, 110.7762), null, HeadingSpec.linear(90.0, 90.0, false));

        // ---- steps, in the order of the script ----
        Routine.Item step1 = routine.follow("path-1");   // line 16
        Routine.Item step2 = routine.command("light", "rgb")   // line 17
                .does(() -> rgb.setPosition(0.611));
        Routine.Item step3 = routine.command("flywheel", "shooter")   // line 18
                .does(() -> shooter.spin(1.0));

        MercurialBackend.run(ctx, routine, drive);
        return null;   // no program to run next
    }).withName("AutoPath Script (static)");
}
