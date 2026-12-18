package io.github.wicrobotics.jitbrain.lang;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/** The fixed words of the script language. LANGUAGE.md explains each one. */
public final class Language {
    private Language() {}

    /** The value of {@code jitbrain:} at the top of a script, and of {@code version} in a mapping file. */
    public static final int VERSION = 1;

    public static final Set<String> TOP_LEVEL = words(
            "jitbrain", "auto", "group", "then", "start", "points", "paths", "steps");

    /** Commands every robot has. Anything else must be defined in the mapping file. */
    public static final Set<String> CORE_COMMANDS = words(
            "follow", "go-to", "translate", "rotate", "hold", "stop", "wait", "log",
            "together", "in-order", "repeat");

    /** Keys a step may carry besides its command. */
    public static final Set<String> MODIFIERS = words(
            "id", "start-after", "start-with", "before", "at-time", "at-location", "when",
            "wait-at-most", "run-at-most", "if-late");

    public static final Set<String> PATH_KEYS = words("from", "to", "curve", "through", "heading", "segments");

    public static final Set<String> HEADING_KEYS = words("tangent", "constant", "linear", "facing", "reverse");

    /** Types a command parameter can have in the mapping file. */
    public static final Set<String> PARAM_TYPES = words("double", "int", "boolean", "string");

    /** Default for {@code at-location: {x, y}} when {@code within} is left out, in inches. */
    public static final double DEFAULT_WITHIN = 3.0;

    /** Default for {@code rotate} when {@code tolerance} is left out, in degrees. */
    public static final double DEFAULT_ROTATE_TOLERANCE = 2.0;

    public static boolean isReserved(String word) {
        return TOP_LEVEL.contains(word) || CORE_COMMANDS.contains(word) || MODIFIERS.contains(word);
    }

    private static Set<String> words(String... w) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(w)));
    }
}
