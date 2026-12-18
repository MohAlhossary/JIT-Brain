package io.github.wicrobotics.jitbrain.util;

/** One mistake (or warning) found in a script or mapping file, with where it is and how to fix it. */
public final class Problem {
    public enum Severity { ERROR, WARNING }

    public final Severity severity;
    public final String file;
    /** 1-based line number, or 0 when the problem is not tied to a line. */
    public final int line;
    public final String message;
    /** A suggestion for fixing it, or null. */
    public final String hint;

    public Problem(Severity severity, String file, int line, String message, String hint) {
        this.severity = severity;
        this.file = file;
        this.line = line;
        this.message = message;
        this.hint = hint;
    }

    public boolean isError() {
        return severity == Severity.ERROR;
    }

    /** For example: {@code blue-near.yaml line 14: unknown command "shot". Did you mean "shoot-pollen"?} */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        if (file != null) sb.append(file).append(' ');
        if (line > 0) sb.append("line ").append(line);
        if (sb.length() > 0) sb.append(": ");
        if (severity == Severity.WARNING) sb.append("warning: ");
        sb.append(message);
        if (hint != null && !hint.isEmpty()) sb.append(' ').append(hint);
        return sb.toString();
    }
}
