package io.github.wicrobotics.jitbrain.mapping;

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

    public DeviceDef(String id, String kind, String className, String config, int line) {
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
