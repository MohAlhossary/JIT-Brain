package io.github.wicrobotics.jitbrain.plan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One step of an autonomous: a command, its arguments and the rules about when it starts. */
public final class Step {
    public enum Kind {
        FOLLOW, GO_TO, TRANSLATE, ROTATE, HOLD, STOP, WAIT, LOG,
        /** A block whose steps all start together. */
        TOGETHER,
        /** A block whose steps run one after another. The top-level {@code steps:} list is one. */
        IN_ORDER,
        /** A command defined in the mapping file. */
        COMMAND;

        public boolean isBlock() {
            return this == TOGETHER || this == IN_ORDER;
        }

        public boolean isDrive() {
            return this == FOLLOW || this == GO_TO || this == TRANSLATE || this == ROTATE
                    || this == HOLD || this == STOP;
        }
    }

    /** The device id that drive commands use. */
    public static final String DRIVE = "drive";

    /** Position in {@link Plan#steps}. */
    public int index;
    /** Never null. The script's {@code id}, or a generated one such as {@code step-3}. */
    public String id;
    /** False when {@link #id} was generated. */
    public boolean idGiven;
    /** The command as written in the script, for example {@code follow} or {@code shoot-pollen}. */
    public String command;
    public Kind kind;
    public int line;
    /** Checked arguments. See LANGUAGE.md for the keys of each core command. */
    public final Map<String, Object> args = new LinkedHashMap<>();
    public final List<Step> children = new ArrayList<>();
    public Step parent;
    public final List<Constraint> constraints = new ArrayList<>();
    /** Seconds, or a negative number for "no limit". */
    public double waitAtMost = -1;
    /** Seconds, or a negative number for "no limit". */
    public double runAtMost = -1;
    /** {@code if-late: run}: start anyway when {@code wait-at-most} runs out, instead of skipping. */
    public boolean runIfLate;
    /** The device this step commands, or null (wait, log and blocks use none). */
    public String device;
    /** True when the step takes time: it can overlap other steps and can be cut short. */
    public boolean takesTime;

    public boolean isBlock() {
        return kind.isBlock();
    }

    public double number(String key) {
        return ((Number) args.get(key)).doubleValue();
    }

    public boolean has(String key) {
        return args.get(key) != null;
    }

    /** For messages: {@code "shoot" (shoot-pollen, line 12)}. */
    public String label() {
        return (idGiven ? "\"" + id + "\" (" + command : "(" + command) + ", line " + line + ")";
    }

    @Override
    public String toString() {
        return id + ":" + command;
    }
}
