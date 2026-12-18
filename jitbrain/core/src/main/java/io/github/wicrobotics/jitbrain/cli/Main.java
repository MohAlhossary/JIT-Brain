package io.github.wicrobotics.jitbrain.cli;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import io.github.wicrobotics.jitbrain.lang.SchemaWriter;
import io.github.wicrobotics.jitbrain.lang.ScriptReader;
import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.mapping.MappingReader;
import io.github.wicrobotics.jitbrain.plan.Plan;
import io.github.wicrobotics.jitbrain.util.Problem;
import io.github.wicrobotics.jitbrain.util.ScriptError;

/**
 * The JIT Brain command line, for use on a computer (the robot needs none of this).
 *
 * <pre>
 *   check  script.yaml [mapping.xml]         check a script and list every mistake
 *   schema [mapping.xml] [-o file]           write the JSON Schema that editors use
 * </pre>
 */
public final class Main {
    private Main() {}

    public static void main(String[] args) {
        System.exit(run(args));
    }

    /** @return 0 on success, 1 when a file has mistakes, 2 for wrong usage */
    public static int run(String[] args) {
        List<String> plain = new ArrayList<>();
        String out = null;
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("-o") && i + 1 < args.length) out = args[++i];
            else plain.add(args[i]);
        }
        if (plain.isEmpty()) return usage();
        try {
            switch (plain.get(0)) {
                case "check":
                    if (plain.size() < 2 || plain.size() > 3) return usage();
                    return check(plain.get(1), plain.size() == 3 ? plain.get(2) : null);
                case "schema":
                    if (plain.size() > 2) return usage();
                    write(out, SchemaWriter.write(plain.size() == 2 ? mapping(plain.get(1)) : null));
                    return 0;
                default:
                    return usage();
            }
        } catch (ScriptError e) {
            System.err.println(e.getMessage());
            return 1;
        } catch (IOException e) {
            System.err.println("Could not read or write a file: " + e.getMessage());
            return 1;
        }
    }

    private static int check(String script, String mappingFile) throws IOException {
        Mapping mapping = mappingFile == null ? null : mapping(mappingFile);
        Plan plan = ScriptReader.read(read(script), new File(script).getName(), mapping);
        for (Problem warning : plan.warnings) System.out.println(warning);
        System.out.println("OK: \"" + plan.name + "\", " + plan.paths.size() + " path(s), "
                + (plan.steps.size() - 1) + " step(s)."
                + (mapping == null ? " (No mapping file given, so commands and conditions were not checked.)" : ""));
        return 0;
    }

    static Mapping mapping(String file) throws IOException {
        return MappingReader.read(read(file), new File(file).getName());
    }

    static String read(String file) throws IOException {
        return new String(Files.readAllBytes(new File(file).toPath()), StandardCharsets.UTF_8);
    }

    static void write(String file, String text) throws IOException {
        if (file == null) {
            System.out.print(text);
        } else {
            Files.write(new File(file).toPath(), text.getBytes(StandardCharsets.UTF_8));
            System.out.println("Wrote " + file);
        }
    }

    private static int usage() {
        System.err.println("JIT Brain command line\n"
                + "  check  <script.yaml> [mapping.xml]     check a script and list every mistake\n"
                + "  schema [mapping.xml] [-o file]         write the JSON Schema that editors use");
        return 2;
    }
}
