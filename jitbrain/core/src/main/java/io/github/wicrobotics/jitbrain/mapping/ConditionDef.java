package io.github.wicrobotics.jitbrain.mapping;

/** One {@code <condition>}: a script word and the true/false device method behind it. */
public final class ConditionDef {
    public final String name;
    public final String device;
    public final String method;
    public final int line;

    public ConditionDef(String name, String device, String method, int line) {
        this.name = name;
        this.device = device;
        this.method = method;
        this.line = line;
    }
}
