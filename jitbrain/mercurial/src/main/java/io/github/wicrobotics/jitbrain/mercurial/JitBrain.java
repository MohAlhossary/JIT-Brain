package io.github.wicrobotics.jitbrain.mercurial;


import com.qualcomm.robotcore.util.RobotLog;

import org.firstinspires.ftc.robotcore.external.Telemetry;

import java.io.File;
import java.util.Locale;

import dev.frozenmilk.dairy.mercurial.ftc.Context;
import dev.frozenmilk.dairy.mercurial.ftc.MercurialFTC;
import io.github.wicrobotics.jitbrain.files.ScriptFolder;
import io.github.wicrobotics.jitbrain.ftc.FtcFiles;
import io.github.wicrobotics.jitbrain.util.Problem;
import io.github.wicrobotics.jitbrain.util.ScriptError;

/**
 * The entry point on the robot. Nothing needs to call this class: MercurialFTC finds the
 * {@link #SCRIPTS} field when the Robot Controller app starts, and from then on every script in
 * {@code /sdcard/FIRST/jitbrain} is an autonomous on the Driver Station.
 *
 * <p>When the app starts:
 * <ol>
 * <li>the files in the app's {@code assets/jitbrain} folder are put on the robot, without
 *     overwriting anything that was edited there (see {@link ScriptFolder#install});</li>
 * <li>Visualizer drawings ({@code name.pp.json}) in the folder are converted to scripts;</li>
 * <li>each {@code .yaml} file is registered under its {@code auto:} name.</li>
 * </ol>
 *
 * <p>A script is read again each time INIT is pressed, so an edited script needs no restart.
 * A <em>new</em> script file needs the Robot Controller app restarted to appear in the list.
 */
public final class JitBrain {
    /** The folder inside {@code /sdcard/FIRST}, and inside the app's assets. */
    public static final String FOLDER = FtcFiles.FOLDER;
    private static final String TAG = MercurialBackend.TAG;
    private static final String DEFAULT_GROUP = "JIT Brain";
    private static final int MAX_PROBLEMS_SHOWN = 8;

    private JitBrain() {
    }

    /**
     * MercurialFTC looks for static fields of exactly this type in every class of the app and calls
     * them at start-up. That is all the registration there is.
     */
    @SuppressWarnings("unused")
    private static final MercurialFTC.ProgramRegistrar SCRIPTS = new MercurialFTC.ProgramRegistrar() {
        @Override
        public void register(MercurialFTC.ProgramRegistrationHelper helper) {
            try {
                registerScripts(helper);
            } catch (Throwable e) {
                // Never let a problem here stop the Robot Controller app from starting.
                RobotLog.ee(TAG, e, "JIT Brain could not register its scripts");
            }
        }
    };

    /** The scripts folder on this robot. */
    public static File folder() {
        return FtcFiles.folder();
    }

    private static void registerScripts(MercurialFTC.ProgramRegistrationHelper helper) {
        final ScriptFolder folder = FtcFiles.prepare();
        for (final ScriptFolder.Entry entry : folder.scripts()) {
            MercurialFTC.RegisterableProgram program = MercurialFTC.autonomous(ctx -> {
                run(ctx, folder, entry.file);
                return null;
            }).withName(entry.name).withGroup(entry.group != null ? entry.group : DEFAULT_GROUP);
            if (entry.then != null) program = program.withTransitionTarget(entry.then);
            helper.register(program);
            RobotLog.ii(TAG, "registered \"" + entry.name + "\" from " + entry.file.getName());
        }
    }

    /**
     * Runs one script as the current OpMode: reads and checks it, builds the robot, waits for PLAY
     * and runs to the end. Any mistake in the script or the mapping file is shown on the Driver
     * Station instead, and the robot does not move.
     */
    public static void run(Context ctx, ScriptFolder folder, File script) {
        Telemetry telemetry = ctx.telemetry();
        try {
            // A drawing may have been copied to the robot since the app started.
            for (String note : folder.convertDrawings()) {
                RobotLog.ii(TAG, note);
                telemetry.addLine(note);
            }
            ScriptFolder.Loaded loaded = folder.load(script);
            for (Problem warning : loaded.plan.warnings) telemetry.addLine("Note: " + warning);
            int steps = loaded.plan.steps.size() - 1;
            String name = loaded.plan.name != null ? loaded.plan.name : script.getName();
            String ready = String.format(Locale.US, "\"%s\" is ready: %d step%s, %s. Press PLAY.", name, steps,
                    steps == 1 ? "" : "s",
                    loaded.cached ? "unchanged since last time" : String.format(Locale.US, "read in %.0f ms", loaded.millis));
            RobotLog.ii(TAG, ready);
            new MercurialBackend(ctx, JitBrain.class.getClassLoader(), ready).run(loaded.plan, loaded.mapping);
        } catch (ScriptError e) {
            FtcFiles.explain(telemetry, e, script);
            showUntilStopped(ctx);
        }
    }

    /**
     * Keeps the messages on the Driver Station until STOP, without running the Mercurial scheduler.
     * A device whose constructor failed half way may already have registered itself with the
     * scheduler; polling it would crash the OpMode and replace the messages with a stack trace.
     */
    private static void showUntilStopped(Context ctx) {
        while (ctx.isActive()) {
            ctx.telemetry().update();
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
