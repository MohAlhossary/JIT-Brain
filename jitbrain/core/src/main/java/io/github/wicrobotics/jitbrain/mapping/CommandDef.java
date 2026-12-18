package io.github.wicrobotics.jitbrain.mapping;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One {@code <command>}: a script word and the device method it calls. */
public final class CommandDef {
    public final String name;
    public final String device;
    public final String method;
    /** Name of the condition that tells when the command has finished, or null. */
    public final String doneWhen;
    /** Method on the same device that stops the command, or null. */
    public final String cancel;
    public final List<ParamDef> params;
    public final int line;

    public CommandDef(String name, String device, String method, String doneWhen, String cancel,
                      List<ParamDef> params, int line) {
        this.name = name;
        this.device = device;
        this.method = method;
        this.doneWhen = doneWhen;
        this.cancel = cancel;
        this.params = Collections.unmodifiableList(new ArrayList<>(params));
        this.line = line;
    }

    public ParamDef param(String name) {
        for (ParamDef p : params) if (p.name.equals(name)) return p;
        return null;
    }

    /**
     * True when the mapping file says the command takes time ({@code done-when} or {@code cancel}).
     * A command whose method returns a running action also takes time; that is only known on the robot.
     */
    public boolean takesTime() {
        return doneWhen != null || cancel != null;
    }
}
