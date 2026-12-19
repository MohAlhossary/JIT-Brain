package io.github.wicrobotics.jitbrain.utils;

/** A mistake in a grammar file, with the line it is on. */
public final class GrammarError extends RuntimeException {
    public final String file;
    public final int line;

    public GrammarError(String file, int line, String message) {
        super(file + " line " + line + ": " + message);
        this.file = file;
        this.line = line;
    }
}
