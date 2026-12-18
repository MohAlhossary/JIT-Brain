package io.github.wicrobotics.jitbrain.cli;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import io.github.wicrobotics.jitbrain.convert.VisualizerConverter;
import io.github.wicrobotics.jitbrain.emit.Emitter;
import io.github.wicrobotics.jitbrain.emit.MercurialJavaEmitter;
import io.github.wicrobotics.jitbrain.emit.MercurialKotlinEmitter;
import io.github.wicrobotics.jitbrain.emit.PedroJavaEmitter;
import io.github.wicrobotics.jitbrain.emit.PedroKotlinEmitter;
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
 *   convert drawing.pp.json [-o script.yaml] [--name "Blue Near"]
 *   emit script.yaml mapping.xml [--as mercurial-java] [--package p] [-o folder]
 *                                            make a script from a Visualizer drawing, or update
 *                                            the paths of an existing script (steps are kept)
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
        String name = null;
        String as = "mercurial-java";
        String packageName = "org.firstinspires.ftc.teamcode";
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("-o") && i + 1 < args.length) out = args[++i];
            else if (args[i].equals("--name") && i + 1 < args.length) name = args[++i];
            else if (args[i].equals("--as") && i + 1 < args.length) as = args[++i];
            else if (args[i].equals("--package") && i + 1 < args.length) packageName = args[++i];
            else plain.add(args[i]);
        }
        if (plain.isEmpty()) return usage();
        try {
            switch (plain.get(0)) {
                case "convert":
                    if (plain.size() != 2) return usage();
                    return convert(plain.get(1), out, name);
                case "check":
                    if (plain.size() < 2 || plain.size() > 3) return usage();
                    return check(plain.get(1), plain.size() == 3 ? plain.get(2) : null);
                case "emit":
                    if (plain.size() != 3) return usage();
                    return emit(plain.get(1), plain.get(2), as, packageName, out);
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
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            return 1;
        } catch (IOException e) {
            System.err.println("Could not read or write a file: " + e.getMessage());
            return 1;
        }
    }

    private static int convert(String drawing, String out, String name) throws IOException {
        File source = new File(drawing);
        if (out == null) {
            String base = source.getName().replaceAll("(?i)(\\.pp)?(\\.json)?$", "");
            out = new File(source.getAbsoluteFile().getParentFile(), base + ".yaml").getPath();
        }
        File target = new File(out);
        VisualizerConverter.Result result;
        if (target.exists()) {
            result = VisualizerConverter.merge(read(out), read(drawing), source.getName());
            if (!result.changed) {
                System.out.println("The drawing has not changed since " + target.getName() + " was last converted. Nothing to do.");
                return 0;
            }
            write(out, result.yaml);
            System.out.println("Updated \"start\" and \"paths\"; everything else in the script is untouched.");
        } else {
            result = VisualizerConverter.convert(read(drawing), source.getName(), name);
            write(out, result.yaml);
        }
        for (String note : result.notes) System.out.println("note: " + note);
        // Reading the result back catches, for example, a step that follows a path the drawing no longer has.
        Plan plan = ScriptReader.read(result.yaml, target.getName(), null);
        for (Problem warning : plan.warnings) System.out.println(warning);
        return 0;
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

    /** Writes a script as source code. {@code out} may be a folder (the file is named after the script) or a file. */
    private static int emit(String script, String mappingFile, String as, String packageName, String out) throws IOException {
        Emitter emitter;
        switch (as) {
            case "mercurial-java": emitter = new MercurialJavaEmitter(packageName); break;
            case "mercurial-kotlin": emitter = new MercurialKotlinEmitter(packageName); break;
            case "pedro-java": emitter = new PedroJavaEmitter(packageName); break;
            case "pedro-kotlin": emitter = new PedroKotlinEmitter(packageName); break;
            default:
                System.err.println("--as must be mercurial-java, mercurial-kotlin, pedro-java or pedro-kotlin, not \"" + as + "\".");
                return 2;
        }
        Mapping mapping = mapping(mappingFile);
        Plan plan = ScriptReader.read(read(script), new File(script).getName(), mapping);
        String source = emitter.emit(plan, mapping);
        if (out != null && new File(out).isDirectory()) out = new File(out, emitter.fileName(plan)).getPath();
        write(out, source);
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
                + "  convert <drawing.pp.json> [-o script.yaml] [--name \"Blue Near\"]\n"
                + "                                         make a script from a Visualizer drawing, or update\n"
                + "                                         the paths of an existing script (steps are kept)\n"
                + "  check  <script.yaml> [mapping.xml]     check a script and list every mistake\n"
                + "  emit   <script.yaml> <mapping.xml> [--as mercurial-java|mercurial-kotlin|pedro-java|pedro-kotlin]\n"
                + "         [--package org.firstinspires.ftc.teamcode] [-o folder-or-file]\n"
                + "                                         write the script as Java or Kotlin source code\n"
                + "  schema [mapping.xml] [-o file]         write the JSON Schema that editors use");
        return 2;
    }
}
