package io.github.wicrobotics.jitbrain.util;

import java.util.ArrayList;
import java.util.List;

/** Collects problems while a file is being read, so one pass can report all of them. */
public final class Problems {
    private final String file;
    private final List<Problem> all = new ArrayList<>();

    public Problems(String file) {
        this.file = file;
    }

    public String file() {
        return file;
    }

    public void error(int line, String message) {
        error(line, message, null);
    }

    public void error(int line, String message, String hint) {
        all.add(new Problem(Problem.Severity.ERROR, file, line, message, hint));
    }

    public void warning(int line, String message, String hint) {
        all.add(new Problem(Problem.Severity.WARNING, file, line, message, hint));
    }

    public boolean hasErrors() {
        for (Problem p : all) if (p.isError()) return true;
        return false;
    }

    public List<Problem> errors() {
        List<Problem> out = new ArrayList<>();
        for (Problem p : all) if (p.isError()) out.add(p);
        return out;
    }

    public List<Problem> warnings() {
        List<Problem> out = new ArrayList<>();
        for (Problem p : all) if (!p.isError()) out.add(p);
        return out;
    }

    /** Throws a {@link ScriptError} holding every error collected so far, if there are any. */
    public void throwIfErrors() {
        if (hasErrors()) throw new ScriptError(errors());
    }
}
