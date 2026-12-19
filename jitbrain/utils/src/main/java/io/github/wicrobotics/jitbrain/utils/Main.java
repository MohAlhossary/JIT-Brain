package io.github.wicrobotics.jitbrain.utils;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * The command line of jitbrain-utils (Gradle runs it as generateLanguage and checkGrammar):
 * <pre>
 * generate GRAMMAR.md Language.java   writes Language.java from the grammar
 * check    GRAMMAR.md Language.java   reports mistakes in the grammar, and whether Language.java is up to date
 * </pre>
 */
public final class Main {
    private Main() {}

    /** How generated files name the grammar, whatever path it was read from. */
    public static final String SOURCE = "jitbrain/GRAMMAR.md";

    public static void main(String[] args) {
        if (args.length != 3 || !(args[0].equals("generate") || args[0].equals("check"))) {
            System.err.println("usage: generate|check GRAMMAR.md Language.java");
            System.exit(2);
        }
        File grammarFile = new File(args[1]);
        File languageFile = new File(args[2]);
        try {
            String expected = generate(grammarFile);
            String current = languageFile.isFile() ? read(languageFile) : null;
            boolean same = expected.equals(normalize(current));
            if (args[0].equals("generate")) {
                if (same) {
                    System.out.println(languageFile.getName() + " is already up to date.");
                } else {
                    Files.write(languageFile.toPath(), expected.getBytes(StandardCharsets.UTF_8));
                    System.out.println("Wrote " + languageFile);
                }
            } else if (same) {
                System.out.println("OK: the grammar is valid and " + languageFile.getName() + " is up to date.");
            } else {
                System.err.println("The grammar is valid, but " + languageFile.getName()
                        + " is out of date. Run: gradlew :jitbrain-utils:generateLanguage");
                System.exit(1);
            }
        } catch (GrammarError e) {
            System.err.println(e.getMessage());
            System.exit(1);
        } catch (IOException e) {
            System.err.println(e);
            System.exit(1);
        }
    }

    /** Reads, checks and generates; throws {@link GrammarError} on a mistake in the grammar. */
    public static String generate(File grammarFile) throws IOException {
        Grammar grammar = GrammarParser.parse(grammarFile.getName(), read(grammarFile));
        return LanguageGenerator.generate(grammar, SOURCE);
    }

    static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    /** Git on Windows may check text files out with CRLF line ends; they do not count as a difference. */
    static String normalize(String text) {
        return text == null ? null : text.replace("\r\n", "\n");
    }
}
