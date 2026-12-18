package org.firstinspires.ftc.teamcode.WIC;

import org.firstinspires.ftc.robotcore.external.Telemetry;
import org.firstinspires.ftc.robotcore.internal.system.AppUtil;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.TreeSet;

import io.github.wicrobotics.jitbrain.util.Names;

/**
 * The robot's numbers and names: which motor is which, servo positions, speeds and timings.
 * They live in a text file, robot.properties, so tuning the robot needs no Java.
 *
 * Two copies of the file exist. The one inside the app (TeamCode/src/main/assets/jitbrain) lists
 * every setting with its default. The one on the robot (/sdcard/FIRST/jitbrain) is what the team
 * edits; whatever it says wins. A setting it does not mention keeps the default.
 */
public final class Settings {
    public static final String FILE = "robot.properties";
    private static final String FOLDER = "jitbrain";

    private final Properties defaults;
    private final Properties robot;
    private final List<String> warnings = new ArrayList<>();

    // The file is read once per change, not once per mechanism.
    private static Settings loaded;
    private static long loadedStamp;

    /**
     * @param defaults every setting there is, with its default
     * @param robot    the team's own values; may be empty
     */
    public Settings(Properties defaults, Properties robot) {
        this.defaults = defaults;
        this.robot = robot;
        for (String key : new TreeSet<>(robot.stringPropertyNames())) {
            if (!defaults.containsKey(key)) {
                String hint = Names.didYouMean(key, defaults.stringPropertyNames());
                warnings.add(FILE + ": there is no setting called \"" + key + "\"." + (hint == null ? "" : " " + hint));
            }
        }
    }

    /** The settings on the robot. */
    public static synchronized Settings load() {
        File file = new File(new File(AppUtil.FIRST_FOLDER, FOLDER), FILE);
        long stamp = file.lastModified() * 31 + file.length();
        if (loaded != null && stamp == loadedStamp) return loaded;
        try {
            Properties defaults = new Properties();
            try (InputStream in = AppUtil.getDefContext().getAssets().open(FOLDER + "/" + FILE)) {
                defaults.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
            loaded = new Settings(defaults, file.isFile() ? read(file) : new Properties());
            loadedStamp = stamp;
            return loaded;
        } catch (IOException e) {
            throw new IllegalStateException(FILE + " could not be read: " + e.getMessage(), e);
        }
    }

    public static Properties read(File file) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = new FileInputStream(file)) {
            properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return properties;
    }

    private long shownAt;

    /**
     * Puts the warnings on the Driver Station. Every mechanism calls this as it is built; the
     * warnings are added once per INIT (calls within a second of each other count as one INIT).
     */
    public synchronized void showWarnings(Telemetry telemetry) {
        long now = System.nanoTime();
        if (shownAt != 0 && now - shownAt < 1_000_000_000L) return;
        shownAt = now;
        for (String warning : warnings) telemetry.addData("WARNING", warning);
    }

    /** Mistakes found in the robot's file, such as a misspelled setting. Empty when all is well. */
    public List<String> warnings() {
        return Collections.unmodifiableList(warnings);
    }

    public String text(String key) {
        String value = robot.getProperty(key);
        if (value == null) value = defaults.getProperty(key);
        if (value == null) throw new IllegalArgumentException(FILE + " has no setting called \"" + key + "\".");
        return value.trim();
    }

    public double number(String key) {
        String value = text(key);
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(FILE + ": " + key + " is \"" + value + "\", which is not a number.");
        }
    }

    /** True for "true", "yes" or "on". */
    public boolean flag(String key) {
        String value = text(key).toLowerCase();
        if (value.equals("true") || value.equals("yes") || value.equals("on")) return true;
        if (value.equals("false") || value.equals("no") || value.equals("off")) return false;
        throw new IllegalArgumentException(FILE + ": " + key + " is \"" + value + "\"; write true or false.");
    }

    /** A comma-separated list, such as "intake left, -intake right". */
    public List<String> list(String key) {
        List<String> items = new ArrayList<>();
        for (String item : text(key).split(",")) {
            if (!item.trim().isEmpty()) items.add(item.trim());
        }
        return items;
    }

    /** A comma-separated list of numbers. */
    public double[] numbers(String key) {
        List<String> items = list(key);
        double[] numbers = new double[items.size()];
        for (int i = 0; i < numbers.length; i++) {
            try {
                numbers[i] = Double.parseDouble(items.get(i));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(FILE + ": " + key + " has \"" + items.get(i) + "\", which is not a number.");
            }
        }
        return numbers;
    }
}
