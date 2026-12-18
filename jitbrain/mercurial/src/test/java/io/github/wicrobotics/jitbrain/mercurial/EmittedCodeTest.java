package io.github.wicrobotics.jitbrain.mercurial;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

import io.github.wicrobotics.jitbrain.TestFiles;
import io.github.wicrobotics.jitbrain.emit.Emitter;
import io.github.wicrobotics.jitbrain.emit.MercurialJavaEmitter;
import io.github.wicrobotics.jitbrain.emit.MercurialKotlinEmitter;
import io.github.wicrobotics.jitbrain.lang.ScriptReader;
import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.mapping.MappingReader;
import io.github.wicrobotics.jitbrain.plan.Plan;

/**
 * "Emitted code must compile": writes a script that uses every feature of the language as Java and
 * hands it to the Java compiler, against the real Mercurial and FTC libraries.
 */
public class EmittedCodeTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void emittedMercurialJavaCompiles() throws Exception {
        Mapping mapping = MappingReader.read(TestFiles.read("sample-mapping.xml"), "sample-mapping.xml");
        Plan plan = ScriptReader.read(TestFiles.read("everything.yaml"), "everything.yaml", mapping);
        assertTrue(plan.warnings.toString(), plan.warnings.isEmpty());

        Emitter emitter = new MercurialJavaEmitter("generated");
        String source = emitter.emit(plan, mapping);
        assertEquals("EveryFeature.java", emitter.fileName(plan));
        File file = new File(temp.newFolder("generated"), emitter.fileName(plan));
        Files.write(file.toPath(), source.getBytes(StandardCharsets.UTF_8));

        String errors = compile(file, temp.newFolder("classes"));
        assertEquals("the emitted file does not compile:\n" + source, "", errors);
        assertTrue(new File(temp.getRoot(), "classes/generated/EveryFeature.class").isFile());
    }

    /**
     * The same for Kotlin. Gradle has no Kotlin compiler in this project, so this test uses the one
     * inside Android Studio (or the one the KOTLINC environment variable names) and is skipped when
     * there is none.
     */
    @Test
    public void emittedMercurialKotlinCompiles() throws Exception {
        File kotlinc = kotlinCompiler();
        Assume.assumeTrue("no Kotlin compiler found", kotlinc != null);

        Mapping mapping = MappingReader.read(TestFiles.read("sample-mapping.xml"), "sample-mapping.xml");
        Plan plan = ScriptReader.read(TestFiles.read("everything.yaml"), "everything.yaml", mapping);
        Emitter emitter = new MercurialKotlinEmitter("generated");
        String source = emitter.emit(plan, mapping);
        assertEquals("EveryFeature.kt", emitter.fileName(plan));
        File file = new File(temp.newFolder("generated"), emitter.fileName(plan));
        Files.write(file.toPath(), source.getBytes(StandardCharsets.UTF_8));

        File classes = temp.newFolder("classes");
        File arguments = new File(temp.getRoot(), "kotlinc-arguments.txt");
        Files.write(arguments.toPath(), Arrays.asList(
                "-classpath", "\"" + System.getProperty("java.class.path").replace("\\", "/") + "\"",
                "-d", "\"" + classes.getPath().replace("\\", "/") + "\"",
                "-no-reflect", "-nowarn", "-jvm-target", "1.8",
                "\"" + file.getPath().replace("\\", "/") + "\""), StandardCharsets.UTF_8);
        File output = new File(temp.getRoot(), "kotlinc-output.txt");
        ProcessBuilder builder = new ProcessBuilder(kotlinc.getPath(), "@" + arguments.getPath())
                .redirectErrorStream(true).redirectOutput(output);
        builder.environment().put("JAVA_HOME", System.getProperty("java.home"));
        int exit = builder.start().waitFor();
        String said = new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8);
        assertEquals("the emitted file does not compile:\n" + said + "\n" + source, 0, exit);
        assertTrue(new File(classes, "generated/EveryFeatureKt.class").isFile());
    }

    private static File kotlinCompiler() {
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

    /**
     * Runs the Java compiler of the JDK the tests run on, with the tests' own class path.
     * (As a separate program: Android unit tests cannot see the compiler's own API.)
     * @return the compiler's complaints; empty when the file compiled
     */
    static String compile(File source, File classes) throws Exception {
        File javac = new File(System.getProperty("java.home"), "bin/javac" + (File.separatorChar == '\\' ? ".exe" : ""));
        assertTrue("no Java compiler at " + javac, javac.isFile());
        // The class path is too long for a Windows command line, so it goes in an argument file.
        File arguments = new File(classes.getParentFile(), "javac-arguments.txt");
        String classPath = System.getProperty("java.class.path").replace("\\", "/");
        Files.write(arguments.toPath(), Arrays.asList(
                "-classpath", "\"" + classPath + "\"",
                "-d", "\"" + classes.getPath().replace("\\", "/") + "\"",
                "-proc:none", "-nowarn", "-encoding", "UTF-8",
                "\"" + source.getPath().replace("\\", "/") + "\""), StandardCharsets.UTF_8);
        File output = new File(classes.getParentFile(), "javac-output.txt");
        Process process = new ProcessBuilder(javac.getPath(), "@" + arguments.getPath())
                .redirectErrorStream(true).redirectOutput(output).start();
        int exit = process.waitFor();
        String said = new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8);
        return exit == 0 ? "" : said;
    }
}
