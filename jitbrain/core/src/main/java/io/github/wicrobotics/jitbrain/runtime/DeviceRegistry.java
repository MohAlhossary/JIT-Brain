package io.github.wicrobotics.jitbrain.runtime;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.wicrobotics.jitbrain.mapping.CommandDef;
import io.github.wicrobotics.jitbrain.mapping.ConditionDef;
import io.github.wicrobotics.jitbrain.mapping.DeviceDef;
import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.mapping.ParamDef;
import io.github.wicrobotics.jitbrain.plan.Step;
import io.github.wicrobotics.jitbrain.util.Names;
import io.github.wicrobotics.jitbrain.util.Problems;
import io.github.wicrobotics.jitbrain.util.ScriptError;

/**
 * Turns a mapping file into live objects: it creates each device, finds each command's and
 * condition's method, and checks that all of it fits together before the robot moves.
 *
 * Everything is checked when the registry is built (at INIT). A missing class, method or configured
 * device is reported then, with the line of the mapping file that names it.
 */
public final class DeviceRegistry implements Robot {
    /** Supplies plain hardware ({@code <servo>}, {@code <motor>}, {@code <crservo>}) by its configured name. */
    public interface Hardware {
        /**
         * @return the hardware object
         * @throws Exception with a message for the user when there is no such device
         */
        Object get(DeviceDef def) throws Exception;
    }

    /**
     * Lets a backend understand what its own kind of command method returns.
     * The Mercurial backend, for example, turns a returned continuation into a running fiber.
     */
    public interface ResultAdapter {
        /** @return an action for this result, or null when this adapter does not recognise it */
        Action adapt(Object result) throws Exception;
    }

    private static final class BoundCommand {
        Object target;
        Method method;
        Method cancel;
        ParamDef[] params;
        Class<?>[] types;
        String doneWhen;
    }

    private static final class BoundCondition {
        Object target;
        Method method;
    }

    private final Map<String, Object> devices = new LinkedHashMap<>();
    private final Map<String, BoundCommand> commands = new HashMap<>();
    private final Map<String, BoundCondition> conditions = new HashMap<>();
    private final List<ResultAdapter> adapters = new ArrayList<>();
    private DriveAdapter drive;

    /**
     * @param services objects a device's constructor may ask for, such as the hardware map and telemetry
     * @param hardware where {@code <servo>}, {@code <motor>} and {@code <crservo>} come from (may be null)
     * @param loader   the class loader that can see the robot's classes
     * @throws ScriptError listing everything in the mapping file that does not match the robot's code
     */
    public DeviceRegistry(Mapping mapping, List<Object> services, Hardware hardware, ClassLoader loader) {
        Problems problems = new Problems(mapping.file);
        for (DeviceDef def : mapping.devices.values()) {
            Object device = create(def, services, hardware, loader, problems);
            if (device == null) continue;
            devices.put(def.id, device);
            if (def.id.equals("drive")) {
                if (device instanceof DriveAdapter) {
                    drive = (DriveAdapter) device;
                } else {
                    problems.error(def.line, "the <drive> class " + def.className + " does not implement DriveAdapter.",
                            "Add \"implements " + DriveAdapter.class.getName() + "\" to it.");
                }
            }
        }
        for (ConditionDef def : mapping.conditions.values()) {
            Object target = devices.get(def.device);
            if (target == null) continue;   // the device itself was already reported
            Method m = find(target, def.method, new ParamDef[0], def.line, problems);
            if (m == null) continue;
            if (m.getReturnType() != boolean.class && m.getReturnType() != Boolean.class) {
                problems.error(def.line, "the condition \"" + def.name + "\" needs a method that returns true or false, but "
                        + signature(m) + " returns " + m.getReturnType().getSimpleName() + ".");
                continue;
            }
            BoundCondition bound = new BoundCondition();
            bound.target = target;
            bound.method = m;
            conditions.put(def.name, bound);
        }
        for (CommandDef def : mapping.commands.values()) {
            Object target = devices.get(def.device);
            if (target == null) continue;
            BoundCommand bound = new BoundCommand();
            bound.target = target;
            bound.params = def.params.toArray(new ParamDef[0]);
            bound.method = find(target, def.method, bound.params, def.line, problems);
            if (def.cancel != null) bound.cancel = find(target, def.cancel, new ParamDef[0], def.line, problems);
            bound.doneWhen = def.doneWhen;
            if (bound.method == null || (def.cancel != null && bound.cancel == null)) continue;
            bound.types = bound.method.getParameterTypes();
            commands.put(def.name, bound);
        }
        problems.throwIfErrors();
    }

    /** Adds a way to understand what command methods return. Adapters are asked in the order they were added. */
    public DeviceRegistry with(ResultAdapter adapter) {
        adapters.add(adapter);
        return this;
    }

    /** The object created for a device id, or null. */
    public Object device(String id) {
        return devices.get(id);
    }

    // ------------------------------------------------------------------ Robot

    @Override
    public DriveAdapter drive() {
        return drive;
    }

    @Override
    public Action run(Step step) throws Exception {
        final BoundCommand bound = commands.get(step.command);
        if (bound == null) throw new IllegalStateException("the command \"" + step.command + "\" is not in the mapping file");
        Object[] args = new Object[bound.params.length];
        for (int i = 0; i < args.length; i++) {
            args[i] = convert(step.args.get(bound.params[i].name), bound.types[i]);
        }
        Object result = invoke(bound.method, bound.target, args);

        Action inner = null;
        if (result instanceof Action) {
            inner = (Action) result;
        } else if (result != null) {
            for (ResultAdapter adapter : adapters) {
                inner = adapter.adapt(result);
                if (inner != null) break;
            }
        }
        if (inner == null && bound.doneWhen == null && bound.cancel == null) return null;   // finished already

        final Action running = inner;
        return new Action() {
            @Override
            public boolean isDone() {
                if (running != null && !running.isDone()) return false;
                if (bound.doneWhen == null) return true;
                try {
                    return condition(bound.doneWhen);
                } catch (Exception e) {
                    throw new IllegalStateException(e.getMessage(), e);
                }
            }

            @Override
            public void cancel() {
                if (running != null) running.cancel();
                if (bound.cancel != null) {
                    try {
                        invoke(bound.cancel, bound.target, new Object[0]);
                    } catch (Exception e) {
                        throw new IllegalStateException(e.getMessage(), e);
                    }
                }
            }
        };
    }

    @Override
    public boolean condition(String name) throws Exception {
        BoundCondition bound = conditions.get(name);
        if (bound == null) throw new IllegalStateException("the condition \"" + name + "\" is not in the mapping file");
        return Boolean.TRUE.equals(invoke(bound.method, bound.target, new Object[0]));
    }

    // ------------------------------------------------------------------ creating devices

    private Object create(DeviceDef def, List<Object> services, Hardware hardware, ClassLoader loader, Problems problems) {
        if (def.isHardware()) {
            if (hardware == null) {
                problems.error(def.line, "<" + def.kind + "> cannot be used here: this backend has no robot hardware.");
                return null;
            }
            try {
                Object device = hardware.get(def);
                if (device != null) return device;
                problems.error(def.line, "there is no " + def.kind + " called \"" + def.config + "\" in the Robot Configuration.");
            } catch (Exception e) {
                problems.error(def.line, "there is no " + def.kind + " called \"" + def.config + "\" in the Robot Configuration.",
                        e.getMessage());
            }
            return null;
        }

        Class<?> type;
        try {
            type = Class.forName(def.className, true, loader);
        } catch (ClassNotFoundException | LinkageError e) {
            problems.error(def.line, "the class " + def.className + " does not exist in the robot's code.",
                    "Check the spelling, including the package name.");
            return null;
        }

        // Use the constructor that asks for the most things we can supply.
        List<Object> available = new ArrayList<>(services);
        available.addAll(devices.values());
        Constructor<?>[] constructors = type.getConstructors();
        Arrays.sort(constructors, new Comparator<Constructor<?>>() {
            @Override
            public int compare(Constructor<?> a, Constructor<?> b) {
                return b.getParameterTypes().length - a.getParameterTypes().length;
            }
        });
        for (Constructor<?> constructor : constructors) {
            Object[] args = resolve(constructor.getParameterTypes(), available);
            if (args == null) continue;
            try {
                return constructor.newInstance(args);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause() == null ? e : e.getCause();
                problems.error(def.line, "creating " + type.getSimpleName() + " failed: " + cause,
                        "The error came from its constructor. A wrong name in the Robot Configuration is a common cause.");
                return null;
            } catch (Exception e) {
                problems.error(def.line, "creating " + type.getSimpleName() + " failed: " + e);
                return null;
            }
        }

        StringBuilder has = new StringBuilder();
        for (Object o : available) {
            if (has.length() > 0) has.append(", ");
            has.append(o.getClass().getSimpleName());
        }
        StringBuilder wants = new StringBuilder();
        for (Constructor<?> constructor : constructors) {
            if (wants.length() > 0) wants.append(" or ");
            wants.append('(');
            Class<?>[] p = constructor.getParameterTypes();
            for (int i = 0; i < p.length; i++) wants.append(i > 0 ? ", " : "").append(p[i].getSimpleName());
            wants.append(')');
        }
        problems.error(def.line, constructors.length == 0
                        ? "the class " + type.getSimpleName() + " has no public constructor."
                        : "none of " + type.getSimpleName() + "'s constructors can be filled in. It asks for "
                        + wants + "; available here: " + has + ".",
                "A device that needs another device must come after it in the mapping file.");
        return null;
    }

    private static Object[] resolve(Class<?>[] wanted, List<Object> available) {
        Object[] args = new Object[wanted.length];
        for (int i = 0; i < wanted.length; i++) {
            for (Object candidate : available) {
                if (wanted[i].isInstance(candidate)) {
                    args[i] = candidate;
                    break;
                }
            }
            if (args[i] == null) return null;
        }
        return args;
    }

    // ------------------------------------------------------------------ finding methods

    private static Method find(Object target, String name, ParamDef[] params, int line, Problems problems) {
        Set<String> sameName = new LinkedHashSet<>();
        Set<String> allNames = new LinkedHashSet<>();
        for (Method m : target.getClass().getMethods()) {
            if (Modifier.isStatic(m.getModifiers())) continue;
            allNames.add(m.getName());
            if (!m.getName().equals(name)) continue;
            sameName.add(signature(m));
            Class<?>[] types = m.getParameterTypes();
            if (types.length != params.length) continue;
            boolean fits = true;
            for (int i = 0; i < types.length; i++) fits &= accepts(types[i], params[i].type);
            if (!fits) continue;
            try {
                m.setAccessible(true);   // public methods of a non-public hardware class
            } catch (RuntimeException ignored) {
                // the plain call below may still work
            }
            return m;
        }
        StringBuilder wanted = new StringBuilder(name).append('(');
        for (int i = 0; i < params.length; i++) wanted.append(i > 0 ? ", " : "").append(params[i].type);
        wanted.append(')');
        String type = target.getClass().getSimpleName();
        if (!sameName.isEmpty()) {
            problems.error(line, type + " has no method " + wanted + ".",
                    "It has " + Names.join(sameName) + ". The <param> elements must match the method's parameters, in order.");
        } else {
            allNames.removeAll(Arrays.asList("equals", "hashCode", "toString", "getClass", "notify", "notifyAll", "wait"));
            problems.error(line, type + " has no method called \"" + name + "\".", Names.didYouMean(name, allNames));
        }
        return null;
    }

    private static String signature(Method m) {
        StringBuilder sb = new StringBuilder(m.getName()).append('(');
        Class<?>[] p = m.getParameterTypes();
        for (int i = 0; i < p.length; i++) sb.append(i > 0 ? ", " : "").append(p[i].getSimpleName());
        return sb.append(')').toString();
    }

    /** Can a Java parameter of this type take a mapping-file parameter of that type? */
    private static boolean accepts(Class<?> java, String type) {
        switch (type) {
            case "double":
                return java == double.class || java == Double.class || java == float.class || java == Float.class;
            case "int":
                return java == int.class || java == Integer.class || java == long.class || java == Long.class
                        || java == double.class || java == Double.class;
            case "boolean":
                return java == boolean.class || java == Boolean.class;
            default:
                return java == String.class || java == CharSequence.class || java == Object.class || java.isEnum();
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object convert(Object value, Class<?> java) {
        if (value instanceof Number) {
            Number n = (Number) value;
            if (java == double.class || java == Double.class) return n.doubleValue();
            if (java == float.class || java == Float.class) return n.floatValue();
            if (java == int.class || java == Integer.class) return n.intValue();
            if (java == long.class || java == Long.class) return n.longValue();
        }
        if (java.isEnum() && value instanceof String) {
            for (Object constant : java.getEnumConstants()) {
                if (((Enum) constant).name().equalsIgnoreCase(((String) value).replace('-', '_'))) return constant;
            }
            throw new IllegalArgumentException("\"" + value + "\" is not one of " + Arrays.toString(java.getEnumConstants()));
        }
        return value;
    }

    private static Object invoke(Method method, Object target, Object[] args) throws Exception {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw e;
        }
    }

    /** The ids of all devices, in the order they were created. */
    public List<String> deviceIds() {
        return Collections.unmodifiableList(new ArrayList<>(devices.keySet()));
    }
}
