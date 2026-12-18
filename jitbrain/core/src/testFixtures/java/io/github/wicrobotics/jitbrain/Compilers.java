package io.github.wicrobotics.jitbrain;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * Hands a source file to a real compiler, for the tests that prove emitted code compiles.
 * The compilers run as separate programs, with the test's own class path.
 */
public final class Compilers {
    private Compilers() {
    }

    /**
     * The Java compiler of the JDK the tests run on.
     *
     * @return the compiler's complaints; empty when the file compiled
     */
    public static String javac(File source, File classes) throws Exception {
        File javac = new File(System.getProperty("java.home"), "bin/javac" + (File.separatorChar == '\\' ? ".exe" : ""));
        if (!javac.isFile()) throw new IllegalStateException("no Java compiler at " + javac);
        return run(javac, classes, Arrays.asList(
                "-classpath", quoted(System.getProperty("java.class.path")),
                "-d", quoted(classes.getPath()),
                "-proc:none", "-nowarn", "-encoding", "UTF-8",
                quoted(source.getPath())));
    }

    /**
     * A Kotlin compiler, if this machine has one: the one the KOTLINC environment variable names,
     * or the one inside Android Studio. Gradle has no Kotlin compiler in this project.
     *
     * @return null when there is none; tests then skip
     */
    public static File kotlinCompiler() {
        String name = File.separatorChar == '\\' ? "kotlinc.bat" : "kotlinc";
        String[] candidates = {
                System.getenv("KOTLINC"),
                System.getenv("LOCALAPPDATA") + "/Programs/Android Studio/plugins/Kotlin/kotlinc/bin/" + name,
                "C:/Program Files/Android/Android Studio/plugins/Kotlin/kotlinc/bin/" + name,
                "/Applications/Android Studio.app/Contents/plugins/Kotlin/kotlinc/bin/" + name,
                "/opt/android-studio/plugins/Kotlin/kotlinc/bin/" + name};
        for (String candidate : candidates) {
            if (candidate != null && new File(candidate).isFile()) return new File(candidate);
        }
        return null;
    }

    /** @return the compiler's complaints; empty when the file compiled */
    public static String kotlinc(File kotlinc, File source, File classes) throws Exception {
        return run(kotlinc, classes, Arrays.asList(
                "-classpath", quoted(System.getProperty("java.class.path")),
                "-d", quoted(classes.getPath()),
                "-no-reflect", "-nowarn", "-jvm-target", "1.8",
                quoted(source.getPath())));
    }

    private static String quoted(String path) {
        return "\"" + path.replace("\\", "/") + "\"";
    }

    private static String run(File compiler, File classes, Iterable<String> arguments) throws Exception {
        // The class path is too long for a Windows command line, so the arguments go in a file.
        File argumentFile = new File(classes.getParentFile(), compiler.getName() + "-arguments.txt");
        Files.write(argumentFile.toPath(), arguments, StandardCharsets.UTF_8);
        File output = new File(classes.getParentFile(), compiler.getName() + "-output.txt");
        ProcessBuilder builder = new ProcessBuilder(compiler.getPath(), "@" + argumentFile.getPath())
                .redirectErrorStream(true).redirectOutput(output);
        builder.environment().put("JAVA_HOME", System.getProperty("java.home"));
        int exit = builder.start().waitFor();
        String said = new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8);
        return exit == 0 ? "" : (said.isEmpty() ? "the compiler failed without a message" : said);
    }
}
