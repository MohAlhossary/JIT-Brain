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

import io.github.wicrobotics.jitbrain.Compilers;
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
 * as Kotlin, and hands each to its compiler, against the real Mercurial and FTC libraries.
 * The device classes the mapping names are in the test folder "sample".
 */
public class EmittedCodeTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private File emit(Emitter emitter, String expectedName) throws Exception {
        Mapping mapping = MappingReader.read(TestFiles.read("sample-mapping.xml"), "sample-mapping.xml");
        Plan plan = ScriptReader.read(TestFiles.read("everything.yaml"), "everything.yaml", mapping);
        assertTrue(plan.warnings.toString(), plan.warnings.isEmpty());
        assertEquals(expectedName, emitter.fileName(plan));
        File file = new File(temp.newFolder("generated"), emitter.fileName(plan));
        Files.write(file.toPath(), emitter.emit(plan, mapping).getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static String source(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void emittedMercurialJavaCompiles() throws Exception {
        File file = emit(new MercurialJavaEmitter("generated"), "EveryFeature.java");
        File classes = temp.newFolder("classes");
        assertEquals("the emitted file does not compile:\n" + source(file), "", Compilers.javac(file, classes));
        assertTrue(new File(classes, "generated/EveryFeature.class").isFile());
    }

    /** Skipped on a machine without a Kotlin compiler (see {@link Compilers#kotlinCompiler}). */
    @Test
    public void emittedMercurialKotlinCompiles() throws Exception {
        File kotlinc = Compilers.kotlinCompiler();
        Assume.assumeTrue("no Kotlin compiler found", kotlinc != null);
        File file = emit(new MercurialKotlinEmitter("generated"), "EveryFeature.kt");
        File classes = temp.newFolder("classes");
        assertEquals("the emitted file does not compile:\n" + source(file), "", Compilers.kotlinc(kotlinc, file, classes));
        assertTrue(new File(classes, "generated/EveryFeatureKt.class").isFile());
    }
}
