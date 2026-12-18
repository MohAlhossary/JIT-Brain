package io.github.wicrobotics.jitbrain.ftc;

import android.content.res.AssetManager;

import com.qualcomm.robotcore.util.RobotLog;

import org.firstinspires.ftc.robotcore.external.Telemetry;
import org.firstinspires.ftc.robotcore.internal.system.AppUtil;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.wicrobotics.jitbrain.files.ScriptFolder;
import io.github.wicrobotics.jitbrain.util.Problem;
import io.github.wicrobotics.jitbrain.util.ScriptError;

/** JIT Brain's files on an FTC robot: where they are, and how the app's defaults get there. */
public final class FtcFiles {
    /** The folder inside {@code /sdcard/FIRST}, and inside the app's assets. */
    public static final String FOLDER = "jitbrain";
    public static final String TAG = "JitBrain";
    private static final int MAX_PROBLEMS_SHOWN = 8;

    private FtcFiles() {
    }

    /** The scripts folder on this robot. */
    public static File folder() {
        return new File(AppUtil.FIRST_FOLDER, FOLDER);
    }

    /**
     * Gets the folder ready, at app start: the files in the app's {@code assets/jitbrain} folder
     * are put on the robot without overwriting anything edited there (see
     * {@link ScriptFolder#install}), and new Visualizer drawings are converted to scripts.
     * Problems are written to the robot log; they never stop the app.
     */
    public static ScriptFolder prepare() {
        ScriptFolder folder = new ScriptFolder(folder());
        try {
            for (String note : folder.install(shippedFiles())) RobotLog.ii(TAG, note);
        } catch (IOException e) {
            RobotLog.ee(TAG, e, "could not copy the scripts that come with the app");
        }
        for (String note : folder.convertDrawings()) RobotLog.ii(TAG, note);
        return folder;
    }

    /** Lists the mistakes in a script or mapping file on the Driver Station. */
    public static void explain(Telemetry telemetry, ScriptError error, File script) {
        List<Problem> problems = error.problems();
        telemetry.addLine("JIT Brain cannot run " + script.getName() + ". The robot will not move.");
        for (int i = 0; i < problems.size(); i++) {
            RobotLog.ee(TAG, problems.get(i).toString());
            if (i < MAX_PROBLEMS_SHOWN) telemetry.addLine((i + 1) + ". " + problems.get(i));
        }
        if (problems.size() > MAX_PROBLEMS_SHOWN) {
            telemetry.addLine("... and " + (problems.size() - MAX_PROBLEMS_SHOWN) + " more (see the robot log).");
        }
        telemetry.addLine("Fix the file in " + script.getParentFile() + " and press INIT again.");
    }

    /** The files in the app's {@code assets/jitbrain} folder. */
    private static Map<String, String> shippedFiles() throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        AssetManager assets = AppUtil.getDefContext().getAssets();
        String[] names = assets.list(FOLDER);
        if (names == null) return files;
        for (String name : names) {
            InputStream in;
            try {
                in = assets.open(FOLDER + "/" + name);
            } catch (IOException e) {
                continue;   // a sub-folder
            }
            try {
                files.put(name, ScriptFolder.read(in));
            } finally {
                in.close();
            }
        }
        return files;
    }
}
