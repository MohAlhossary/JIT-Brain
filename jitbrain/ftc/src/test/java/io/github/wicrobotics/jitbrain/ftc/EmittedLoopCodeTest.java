package io.github.wicrobotics.jitbrain.ftc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import io.github.wicrobotics.jitbrain.Compilers;
import io.github.wicrobotics.jitbrain.TestFiles;
import io.github.wicrobotics.jitbrain.emit.Emitter;
import io.github.wicrobotics.jitbrain.emit.PedroJavaEmitter;
import io.github.wicrobotics.jitbrain.emit.PedroKotlinEmitter;
import io.github.wicrobotics.jitbrain.lang.ScriptReader;
import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.mapping.MappingReader;
import io.github.wicrobotics.jitbrain.plan.Plan;

/**
 * The code "jitbrain emit --as pedro-java" (and pedro-kotlin) writes for a robot without Mercurial:
 * a script that uses every feature of the language is emitted and handed to the compiler, against
 * the real FTC SDK and {@link FtcLoop}. The device classes are in the test folder "loopsample".
 */
public class EmittedLoopCodeTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private File emit(Emitter emitter, String expectedName) throws Exception {
        // the same script and mapping as the Mercurial test, with device classes that need no Mercurial
        Mapping mapping = MappingReader.read(TestFiles.read("sample-mapping.xml").replace("class=\"sample.", "class=\"loopsample."),
                "sample-mapping.xml");
        Plan plan = ScriptReader.read(TestFiles.read("everything.yaml"), "everything.yaml", mapping);
        assertEquals(expectedName, emitter.fileName(plan));
        String source = emitter.emit(plan, mapping);
        assertFalse(source, source.contains("mercurial"));
        File file = new File(temp.newFolder("generated"), emitter.fileName(plan));
        Files.write(file.toPath(), source.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static String source(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void emittedJavaCompiles() throws Exception {
        File file = emit(new PedroJavaEmitter("generated"), "EveryFeature.java");
        File classes = temp.newFolder("classes");
        assertEquals("the emitted file does not compile:\n" + source(file), "", Compilers.javac(file, classes));
        assertTrue(new File(classes, "generated/EveryFeature.class").isFile());
    }

    /** Skipped on a machine without a Kotlin compiler (see {@link Compilers#kotlinCompiler}). */
    @Test
    public void emittedKotlinCompiles() throws Exception {
        File kotlinc = Compilers.kotlinCompiler();
        Assume.assumeTrue("no Kotlin compiler found", kotlinc != null);
        File file = emit(new PedroKotlinEmitter("generated"), "EveryFeature.kt");
        File classes = temp.newFolder("classes");
        assertEquals("the emitted file does not compile:\n" + source(file), "", Compilers.kotlinc(kotlinc, file, classes));
        assertTrue(new File(classes, "generated/EveryFeature.class").isFile());
    }
}
