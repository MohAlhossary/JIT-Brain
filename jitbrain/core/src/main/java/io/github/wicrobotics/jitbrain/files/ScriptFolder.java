package io.github.wicrobotics.jitbrain.files;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import io.github.wicrobotics.jitbrain.convert.VisualizerConverter;
import io.github.wicrobotics.jitbrain.lang.ScriptReader;
import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.mapping.MappingReader;
import io.github.wicrobotics.jitbrain.plan.Plan;
import io.github.wicrobotics.jitbrain.util.ScriptError;
import io.github.wicrobotics.jitbrain.yaml.YNode;
import io.github.wicrobotics.jitbrain.yaml.YamlParser;

/**
 * The folder on the robot that holds the scripts, the mapping file and any drawings:
 * {@code /sdcard/FIRST/jitbrain} on a Control Hub.
 *
 * Uses only {@code java.io}, which every Android version has.
 */
public final class ScriptFolder {
    public static final String MAPPING_FILE = "mapping.xml";
    private static final String DRAWING_SUFFIX = ".pp.json";
    private static final String SHIPPED_FILE = ".shipped";

    /** One script in the folder, as the Driver Station should list it. */
    public static final class Entry {
        public final File file;
        /** The name on the Driver Station: the script's {@code auto:} line, else its file name. */
        public final String name;
        public final String group;
        /** The TeleOp to preselect afterwards ({@code then:}), or null. */
        public final String then;

        Entry(File file, String name, String group, String then) {
            this.file = file;
            this.name = name;
            this.group = group;
            this.then = then;
        }
    }

    /** A script and mapping file, read and checked. */
    public static final class Loaded {
        public final Plan plan;
        public final Mapping mapping;
        /** How long reading took, in milliseconds. */
        public final double millis;
        /** True when neither file had changed since it was last read, so nothing was read again. */
        public final boolean cached;

        Loaded(Plan plan, Mapping mapping, double millis, boolean cached) {
            this.plan = plan;
            this.mapping = mapping;
            this.millis = millis;
            this.cached = cached;
        }
    }

    /** Plans already read, by script path. Kept for as long as the app runs. */
    private static final Map<String, Object[]> CACHE = new HashMap<>();

    private final File dir;

    public ScriptFolder(File dir) {
        this.dir = dir;
    }

    public File dir() {
        return dir;
    }

    // ------------------------------------------------------------------ files that come with the app

    /**
     * Puts the files that come with the app into the folder, without ever losing an edit made on
     * the robot:
     * <ul>
     * <li>a file that is not on the robot yet is copied;</li>
     * <li>a file the app brings a newer version of replaces the robot's copy, if nobody edited that copy;</li>
     * <li>if the robot's copy was edited as well, it is kept, and the app's version is saved next
     *     to it as {@code name.from-app} for comparison.</li>
     * </ul>
     *
     * @param shipped file name to contents
     * @return what was done, one line per file touched
     */
    public List<String> install(Map<String, String> shipped) throws IOException {
        List<String> notes = new ArrayList<>();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create the folder " + dir);
        Properties record = new Properties();
        File recordFile = new File(dir, SHIPPED_FILE);
        if (recordFile.isFile()) {
            InputStream in = new FileInputStream(recordFile);
            try {
                record.load(in);
            } finally {
                in.close();
            }
        }
        boolean recordChanged = false;
        for (Map.Entry<String, String> e : shipped.entrySet()) {
            String name = e.getKey();
            String fromApp = e.getValue();
            String hash = hash(fromApp);
            String recorded = record.getProperty(name);
            File onRobot = new File(dir, name);
            if (hash.equals(recorded) && onRobot.isFile()) continue;   // nothing new from the app
            if (!onRobot.isFile()) {
                write(onRobot, fromApp);
                notes.add(name + ": copied from the app.");
            } else {
                String current = hash(read(onRobot));
                if (current.equals(hash)) {
                    // already the same
                } else if (current.equals(recorded)) {
                    write(onRobot, fromApp);
                    notes.add(name + ": updated from the app.");
                } else {
                    write(new File(dir, name + ".from-app"), fromApp);
                    notes.add(name + ": the copy on the robot was edited, so it was kept. The app's newer version is saved as "
                            + name + ".from-app.");
                }
            }
            record.setProperty(name, hash);
            recordChanged = true;
        }
        if (recordChanged) {
            OutputStream out = new FileOutputStream(recordFile);
            try {
                record.store(out, "JIT Brain: the files this app has brought, to tell robot-side edits apart. Do not edit.");
            } finally {
                out.close();
            }
        }
        return notes;
    }

    // ------------------------------------------------------------------ drawings

    /**
     * Converts every Visualizer drawing ({@code name.pp.json}) in the folder. A new drawing makes a
     * new script {@code name.yaml}. A drawing that changed replaces only the {@code start} and
     * {@code paths} of its script, after saving the old script as {@code name.yaml.bak}; the steps
     * are never touched.
     */
    public List<String> convertDrawings() {
        List<String> notes = new ArrayList<>();
        for (File drawing : list()) {
            String fileName = drawing.getName();
            if (!fileName.endsWith(DRAWING_SUFFIX)) continue;
            String base = fileName.substring(0, fileName.length() - DRAWING_SUFFIX.length());
            File script = new File(dir, base + ".yaml");
            try {
                String json = read(drawing);
                if (!script.isFile()) {
                    VisualizerConverter.Result result = VisualizerConverter.convert(json, fileName, null);
                    write(script, result.yaml);
                    notes.add(fileName + ": made the new script " + script.getName() + ".");
                    for (String note : result.notes) notes.add("  " + note);
                } else {
                    String existing = read(script);
                    VisualizerConverter.Result result = VisualizerConverter.merge(existing, json, fileName);
                    if (!result.changed) continue;
                    write(new File(dir, script.getName() + ".bak"), existing);
                    write(script, result.yaml);
                    notes.add(fileName + ": the drawing changed, so the paths in " + script.getName()
                            + " were replaced (old script saved as " + script.getName() + ".bak).");
                    for (String note : result.notes) notes.add("  " + note);
                }
            } catch (ScriptError e) {
                notes.add(fileName + ": could not be converted. " + e.getMessage());
            } catch (IOException | RuntimeException e) {
                notes.add(fileName + ": could not be converted. " + (e.getMessage() != null ? e.getMessage() : e.toString()));
            }
        }
        return notes;
    }

    // ------------------------------------------------------------------ scripts

    /** The scripts in the folder, in file-name order. A script with mistakes is still listed. */
    public List<Entry> scripts() {
        List<Entry> entries = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (File file : list()) {
            String fileName = file.getName();
            if (!fileName.endsWith(".yaml") && !fileName.endsWith(".yml")) continue;
            String base = fileName.substring(0, fileName.lastIndexOf('.'));
            String name = null;
            String group = null;
            String then = null;
            try {
                YNode root = YamlParser.parse(read(file), fileName);
                if (root.isMap()) {
                    name = text(root, "auto");
                    group = text(root, "group");
                    then = text(root, "then");
                }
            } catch (IOException | RuntimeException e) {
                // The mistake is shown when the script is selected and INIT is pressed.
            }
            if (name == null) name = base;
            if (!used.add(name)) {
                name = name + " (" + base + ")";
                used.add(name);
            }
            entries.add(new Entry(file, name, group, then));
        }
        return entries;
    }

    private static String text(YNode map, String key) {
        YNode value = map.get(key);
        return value != null && value.isScalar() && !value.text.trim().isEmpty() ? value.text.trim() : null;
    }

    /**
     * Reads and checks a script together with the folder's mapping file.
     * If neither file has changed since last time, the earlier result is returned at once.
     *
     * @throws ScriptError listing every mistake found
     */
    public Loaded load(File script) {
        long began = System.nanoTime();
        File mappingFile = new File(dir, MAPPING_FILE);
        String yaml;
        String xml;
        try {
            yaml = read(script);
        } catch (IOException e) {
            throw new ScriptError(script.getName(), 0, "the script could not be read: " + e.getMessage() + ".", null);
        }
        try {
            xml = read(mappingFile);
        } catch (IOException e) {
            throw new ScriptError(MAPPING_FILE, 0, "there is no " + MAPPING_FILE + " in " + dir + ".",
                    "The mapping file says which Java method each robot command runs. See LANGUAGE.md.");
        }
        String key = hash(yaml) + hash(xml);
        synchronized (CACHE) {
            Object[] hit = CACHE.get(script.getPath());
            if (hit != null && hit[0].equals(key)) {
                return new Loaded((Plan) hit[1], (Mapping) hit[2], (System.nanoTime() - began) / 1e6, true);
            }
        }
        Mapping mapping = MappingReader.read(xml, MAPPING_FILE);
        Plan plan = ScriptReader.read(yaml, script.getName(), mapping);
        synchronized (CACHE) {
            CACHE.put(script.getPath(), new Object[]{key, plan, mapping});
        }
        return new Loaded(plan, mapping, (System.nanoTime() - began) / 1e6, false);
    }

    // ------------------------------------------------------------------ small helpers

    private File[] list() {
        File[] files = dir.listFiles();
        if (files == null) return new File[0];
        Arrays.sort(files);
        return files;
    }

    public static String read(File file) throws IOException {
        InputStream in = new FileInputStream(file);
        try {
            return read(in);
        } finally {
            in.close();
        }
    }

    /** Reads a whole stream as UTF-8 text. Does not close it. */
    public static String read(InputStream in) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) bytes.write(buffer, 0, n);
        return new String(bytes.toByteArray(), "UTF-8");
    }

    public static void write(File file, String text) throws IOException {
        OutputStream out = new FileOutputStream(file);
        try {
            out.write(text.getBytes("UTF-8"));
        } finally {
            out.close();
        }
    }

    /** A fingerprint of a text, the same whichever line endings it was saved with. */
    static String hash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(text.replace("\r\n", "\n").getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
