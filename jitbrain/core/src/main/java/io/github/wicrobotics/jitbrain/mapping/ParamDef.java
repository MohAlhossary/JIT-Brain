package io.github.wicrobotics.jitbrain.mapping;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** One {@code <param>} of a command: its name, type, limits and named values. */
public final class ParamDef {
    public final String name;
    /** double, int, boolean or string. */
    public final String type;
    /** Lowest allowed value, or null. */
    public final Double min;
    /** Highest allowed value, or null. */
    public final Double max;
    /** Value used when the script leaves the parameter out, already converted; null means "required". */
    public final Object defaultValue;
    /** Named values such as blue = 0.611, already converted to {@link #type}. */
    public final Map<String, Object> values;
    public final int line;

    public ParamDef(String name, String type, Double min, Double max, Object defaultValue,
                    Map<String, Object> values, int line) {
        this.name = name;
        this.type = type;
        this.min = min;
        this.max = max;
        this.defaultValue = defaultValue;
        this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
        this.line = line;
    }

    public boolean isRequired() {
        return defaultValue == null;
    }

    /**
     * Converts text from a script or mapping file to this parameter's type.
     * @return the value, or null when the text does not fit the type
     */
    public static Object convert(String type, String text) {
        try {
            switch (type) {
                case "double": {
                    double d = Double.parseDouble(text.trim());
                    return Double.isNaN(d) || Double.isInfinite(d) ? null : (Object) d;
                }
                case "int": {
                    double d = Double.parseDouble(text.trim());
                    return d == Math.rint(d) && Math.abs(d) < Integer.MAX_VALUE ? (Object) (int) d : null;
                }
                case "boolean":
                    return text.equals("true") ? Boolean.TRUE : text.equals("false") ? Boolean.FALSE : null;
                default:
                    return text;
            }
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
