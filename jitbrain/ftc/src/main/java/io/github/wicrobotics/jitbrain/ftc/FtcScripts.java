package io.github.wicrobotics.jitbrain.ftc;

import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.robotcore.eventloop.opmode.OpModeManager;
import com.qualcomm.robotcore.util.RobotLog;

import org.firstinspires.ftc.robotcore.internal.opmode.OpModeMeta;

import java.io.File;

import io.github.wicrobotics.jitbrain.files.ScriptFolder;

/**
 * Puts one autonomous entry on the Driver Station for every script in {@code /sdcard/FIRST/jitbrain},
 * each running in a plain LinearOpMode ({@link FtcLoop}): JIT Brain without Mercurial.
 *
 * It is switched on from your own code, with one small class in TeamCode:
 * <pre>
 * public class Scripts {
 *     &#64;OpModeRegistrar
 *     public static void register(OpModeManager manager) {
 *         FtcScripts.register(manager);
 *     }
 * }
 * </pre>
 * Do not add that class to an app that uses jitbrain-mercurial: that module already lists the
 * scripts, and every script would appear twice.
 *
 * An edited script takes effect at the next INIT. A new script file needs the Robot Controller
 * app restarted to appear in the list.
 */
public final class FtcScripts {
    private static final String DEFAULT_GROUP = "JIT Brain";

    private FtcScripts() {
    }

    public static void register(OpModeManager manager) {
        try {
            final ScriptFolder folder = FtcFiles.prepare();
            for (ScriptFolder.Entry entry : folder.scripts()) {
                OpModeMeta.Builder meta = new OpModeMeta.Builder()
                        .setName(entry.name)
                        .setGroup(entry.group != null ? entry.group : DEFAULT_GROUP)
                        .setFlavor(OpModeMeta.Flavor.AUTONOMOUS);
                if (entry.then != null) meta.setTransitionTarget(entry.then);
                manager.register(meta.build(), new ScriptOpMode(folder, entry.file));
                RobotLog.ii(FtcFiles.TAG, "registered \"" + entry.name + "\" from " + entry.file.getName());
            }
        } catch (Throwable e) {
            // Never let a problem here stop the Robot Controller app from starting.
            RobotLog.ee(FtcFiles.TAG, e, "JIT Brain could not register its scripts");
        }
    }

    /** The OpMode behind one script. */
    public static final class ScriptOpMode extends LinearOpMode {
        private final ScriptFolder folder;
        private final File script;

        public ScriptOpMode(ScriptFolder folder, File script) {
            this.folder = folder;
            this.script = script;
        }

        @Override
        public void runOpMode() {
            FtcLoop.run(this, folder, script);
        }
    }
}
