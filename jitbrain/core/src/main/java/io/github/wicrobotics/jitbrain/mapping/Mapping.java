package io.github.wicrobotics.jitbrain.mapping;

import java.util.LinkedHashMap;
import java.util.Map;

/** The mapping file after it has been read and checked: devices, commands and conditions. */
public final class Mapping {
    public String file;
    /** Devices by id, in file order. The drive, when there is one, has the id {@code drive}. */
    public final Map<String, DeviceDef> devices = new LinkedHashMap<>();
    public final Map<String, CommandDef> commands = new LinkedHashMap<>();
    public final Map<String, ConditionDef> conditions = new LinkedHashMap<>();

    public DeviceDef drive() {
        return devices.get("drive");
    }

    /** A mapping with nothing in it: only core commands are available and there is no drive. */
    public static Mapping empty() {
        return new Mapping();
    }
}
