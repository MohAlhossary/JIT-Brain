package io.github.wicrobotics.jitbrain.ftc;

import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.robotcore.util.RobotLog;

import org.firstinspires.ftc.robotcore.external.Telemetry;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

import io.github.wicrobotics.jitbrain.files.ScriptFolder;
import io.github.wicrobotics.jitbrain.geometry.Pose;
import io.github.wicrobotics.jitbrain.plan.Plan;
import io.github.wicrobotics.jitbrain.routine.Routine;
import io.github.wicrobotics.jitbrain.runtime.Clock;
import io.github.wicrobotics.jitbrain.runtime.DeviceRegistry;
import io.github.wicrobotics.jitbrain.runtime.DriveAdapter;
import io.github.wicrobotics.jitbrain.runtime.LoopBackend;
import io.github.wicrobotics.jitbrain.runtime.Periodic;
import io.github.wicrobotics.jitbrain.runtime.PlanRun;
import io.github.wicrobotics.jitbrain.runtime.Progress;
import io.github.wicrobotics.jitbrain.util.Problem;
import io.github.wicrobotics.jitbrain.util.ScriptError;

/**
 * Runs JIT Brain in a plain FTC {@link LinearOpMode}: no Mercurial, no scheduler library.
 * One loop does everything: update the devices, move the steps on, show the progress.
 *
 * A device that has work to do on every loop (a drive that follows a path, a flywheel under speed
 * control) implements {@link Periodic}; it is updated once per loop from PLAY until STOP.
 */
public final class FtcLoop {
    private FtcLoop() {
    }

    /**
     * Runs a routine written in Java (see {@link Routine}, and "jitbrain emit --as pedro-java"):
     * waits for PLAY, runs to the end, then keeps the devices updated until STOP.
     *
     * @param drive   the drivetrain, or null if the routine has no drive steps
     * @param devices the robot's devices; those that are {@link Periodic} are updated on every loop
     */
    public static void run(LinearOpMode opMode, Routine routine, DriveAdapter drive, Object... devices) {
        String[] lastMessage = {"-"};
        PlanRun run = routine.build(drive, Clock.SYSTEM, log(lastMessage));
        List<Object> all = new ArrayList<>(Arrays.asList(devices));
        if (drive != null) all.add(drive);
        int steps = routine.plan().steps.size() - 1;
        loop(opMode, routine.plan(), run, drive, all, lastMessage,
                "\"" + routine.plan().name + "\" is ready: " + steps + " step" + (steps == 1 ? "" : "s") + ". Press PLAY.");
    }

    /**
     * Runs one script: reads and checks it, builds the robot from the mapping file, waits for
     * PLAY and runs to the end. Any mistake in the script or the mapping file is shown on the
     * Driver Station instead, and the robot does not move.
     *
     * A device class may ask for the {@link LinearOpMode}, the HardwareMap, the Telemetry or a
     * {@link Clock} in its constructor, and for devices listed above it in the mapping file.
     */
    public static void run(LinearOpMode opMode, ScriptFolder folder, File script) {
        Telemetry telemetry = opMode.telemetry;
        try {
            // A drawing may have been copied to the robot since the app started.
            for (String note : folder.convertDrawings()) RobotLog.ii(FtcFiles.TAG, note);
            ScriptFolder.Loaded loaded = folder.load(script);
            for (Problem warning : loaded.plan.warnings) RobotLog.ww(FtcFiles.TAG, warning.toString());
            DeviceRegistry robot = new DeviceRegistry(loaded.mapping,
                    Arrays.<Object>asList(opMode, opMode.hardwareMap, telemetry, Clock.SYSTEM),
                    new FtcHardware(opMode.hardwareMap), FtcLoop.class.getClassLoader());
            String[] lastMessage = {"-"};
            PlanRun run = new PlanRun(loaded.plan, robot, Clock.SYSTEM, log(lastMessage));
            if (robot.drive() != null) robot.drive().setStartPose(loaded.plan.start);
            int steps = loaded.plan.steps.size() - 1;
            String name = loaded.plan.name != null ? loaded.plan.name : script.getName();
            loop(opMode, loaded.plan, run, robot.drive(), robot.devices(), lastMessage,
                    String.format(Locale.US, "\"%s\" is ready: %d step%s. Press PLAY.", name, steps, steps == 1 ? "" : "s"));
        } catch (ScriptError e) {
            telemetry.setAutoClear(false);
            FtcFiles.explain(telemetry, e, script);
            while (!opMode.isStopRequested()) {
                telemetry.update();
                opMode.sleep(100);
            }
        }
    }

    private static PlanRun.Log log(final String[] lastMessage) {
        return new PlanRun.Log() {
            @Override
            public void message(String text) {
                RobotLog.ii(FtcFiles.TAG, text);
                lastMessage[0] = text;
            }
        };
    }

    private static void loop(final LinearOpMode opMode, final Plan plan, PlanRun run, final DriveAdapter drive,
                             Collection<?> devices, final String[] lastMessage, final String ready) {
        final Telemetry telemetry = opMode.telemetry;
        final double[] finishedAt = {-1};
        LoopBackend.run(run, devices, new LoopBackend.Host() {
            @Override
            public boolean waitForStart() {
                while (opMode.opModeInInit()) {
                    telemetry.addData("JIT Brain", ready);
                    showPose();
                    telemetry.update();
                    opMode.idle();
                }
                return !opMode.isStopRequested();
            }

            @Override
            public boolean isActive() {
                return opMode.opModeIsActive();
            }

            @Override
            public void loop(PlanRun r) {
                if (r.isOver() && finishedAt[0] < 0) finishedAt[0] = r.time();
                Progress progress = Progress.of(plan, r, finishedAt[0]);
                telemetry.addData("JIT Brain", progress.time);
                telemetry.addData("Running", progress.running);
                telemetry.addData("Steps", progress.steps);
                showPose();
                telemetry.addData("Last message", lastMessage[0]);
                telemetry.update();
            }

            private void showPose() {
                if (drive == null) return;
                Pose p = drive.pose();
                telemetry.addData("Pose", String.format(Locale.US, "x %.1f  y %.1f  heading %.0f", p.x, p.y, p.heading));
            }
        });
    }
}
