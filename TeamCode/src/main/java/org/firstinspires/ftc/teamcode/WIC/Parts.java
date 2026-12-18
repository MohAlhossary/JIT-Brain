package org.firstinspires.ftc.teamcode.WIC;

import com.qualcomm.robotcore.hardware.HardwareDevice;
import com.qualcomm.robotcore.hardware.HardwareMap;

import org.firstinspires.ftc.robotcore.external.Telemetry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Finds a mechanism's motors or servos by the names robot.properties gives them.
 *
 * A setting such as {@code intake.motors = intake left, -intake right} lists names from the Robot
 * Configuration. A minus in front means "this one runs the other way round".
 *
 * A name the Robot Configuration does not have stops INIT with a message that says which setting
 * to change. With {@code hardware.missing = warn} the mechanism instead carries on without that
 * part (useful while the robot is still being built) and the warning stays on the Driver Station.
 */
public final class Parts {
    private Parts() {
    }

    /** Where motors and servos come from: the robot's HardwareMap, or pretend ones in a desktop test. */
    public interface Source {
        /** The device with that name if it is of that type, otherwise null. */
        <T> T get(Class<T> type, String name);

        /** The names of all devices of that type. */
        Collection<String> names(Class<?> type);
    }

    public static Source of(final HardwareMap map) {
        return new Source() {
            @Override
            public <T> T get(Class<T> type, String name) {
                return map.tryGet(type, name);
            }

            @Override
            public Collection<String> names(Class<?> type) {
                return map.getAllNames(type.asSubclass(HardwareDevice.class));
            }
        };
    }

    static final class Part<T> {
        final String name;
        final T device;
        final boolean reversed;

        Part(String name, T device, boolean reversed) {
            this.name = name;
            this.device = device;
            this.reversed = reversed;
        }
    }

    /**
     * @param what the word for the message: "motor", "servo"
     * @param key  the setting that lists the names
     */
    static <T> List<Part<T>> find(Source source, Class<T> type, String what, Settings settings, String key,
                                  Telemetry telemetry) {
        settings.showWarnings(telemetry);
        List<Part<T>> parts = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String entry : settings.list(key)) {
            boolean reversed = entry.startsWith("-");
            String name = reversed ? entry.substring(1).trim() : entry;
            T device = source.get(type, name);
            if (device == null) missing.add(name);
            else parts.add(new Part<>(name, device, reversed));
        }
        if (!missing.isEmpty()) {
            StringBuilder message = new StringBuilder(Settings.FILE).append(", ").append(key)
                    .append(": the Robot Configuration has no ").append(what).append(" called ");
            for (int i = 0; i < missing.size(); i++) {
                message.append(i == 0 ? "" : i == missing.size() - 1 ? " or " : ", ").append('"').append(missing.get(i)).append('"');
            }
            message.append(". It has: ").append(source.names(type)).append('.');
            if (!settings.text("hardware.missing").equalsIgnoreCase("warn")) {
                throw new IllegalArgumentException(message.toString());
            }
            telemetry.addData("WARNING", message.toString());
        }
        return parts;
    }
}
