package io.github.wicrobotics.jitbrain.mapping;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One {@code <drive>}, {@code <device>}, {@code <servo>}, {@code <motor>} or {@code <crservo>} line. */
public final class DeviceDef {
    /** The name commands and conditions use to refer to this device. */
    public final String id;
    /** The XML element name: drive, device, servo, motor or crservo. */
    public final String kind;
    /** Full Java class name for drive and device, otherwise null. */
    public final String className;
    /** The name in the Robot Configuration for servo, motor and crservo, otherwise null. */
    public final String config;
    public final int line;
    /**
     * Ids of the devices the class's constructor takes, in order ({@code needs="intake shooter"}),
     * or empty. Only "jitbrain emit" reads it: the robot itself fills constructors in by type.
     */
    public final List<String> needs;

    public DeviceDef(String id, String kind, String className, String config, int line) {
        this(id, kind, className, config, line, Collections.<String>emptyList());
    }

    public DeviceDef(String id, String kind, String className, String config, int line, List<String> needs) {
        this.needs = Collections.unmodifiableList(new ArrayList<>(needs));
        this.id = id;
        this.kind = kind;
        this.className = className;
        this.config = config;
        this.line = line;
    }

    /** True for plain hardware taken straight from the Robot Configuration. */
    public boolean isHardware() {
        return className == null;
    }
}
