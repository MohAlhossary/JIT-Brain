package io.github.wicrobotics.jitbrain.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Thrown when a script or mapping file cannot be used. Carries every problem found, not only the first. */
public final class ScriptError extends RuntimeException {
    private final List<Problem> problems;

    public ScriptError(List<Problem> problems) {
        super(format(problems));
        this.problems = Collections.unmodifiableList(new ArrayList<>(problems));
    }

    public ScriptError(String file, int line, String message, String hint) {
        this(Collections.singletonList(new Problem(Problem.Severity.ERROR, file, line, message, hint)));
    }

    public List<Problem> problems() {
        return problems;
    }

    private static String format(List<Problem> problems) {
        StringBuilder sb = new StringBuilder();
        for (Problem p : problems) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(p);
        }
        return sb.toString();
    }
}
