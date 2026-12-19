package io.github.wicrobotics.jitbrain.utils;

import static org.junit.Assert.assertEquals;

import java.io.File;

import org.junit.Test;

/** The committed Language.java must be what jitbrain/GRAMMAR.md generates. */
public class LanguageUpToDateTest {
    @Test
    public void languageJavaMatchesTheGrammar() throws Exception {
        File grammar = new File(System.getProperty("jitbrain.grammar", "../GRAMMAR.md"));
        File language = new File(System.getProperty("jitbrain.language",
                "../core/src/main/java/io/github/wicrobotics/jitbrain/lang/Language.java"));
        assertEquals("Language.java is out of date with GRAMMAR.md. Run: gradlew :jitbrain-utils:generateLanguage",
                Main.generate(grammar), Main.normalize(Main.read(language)));
    }
}
