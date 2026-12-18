package org.firstinspires.ftc.teamcode.WIC.brain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.qualcomm.robotcore.hardware.CRServo;
import com.qualcomm.robotcore.hardware.DcMotorEx;
import com.qualcomm.robotcore.hardware.HardwareDevice;
import com.qualcomm.robotcore.hardware.Servo;

import org.firstinspires.ftc.robotcore.external.Telemetry;
import org.firstinspires.ftc.teamcode.WIC.Elevator;
import org.firstinspires.ftc.teamcode.WIC.Intake;
import org.firstinspires.ftc.teamcode.WIC.Parts;
import org.firstinspires.ftc.teamcode.WIC.Settings;
import org.firstinspires.ftc.teamcode.WIC.Shooter;
import org.firstinspires.ftc.teamcode.WIC.Sorter;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

import dev.frozenmilk.dairy.mercurial.Mercurial;
import io.github.wicrobotics.jitbrain.files.ScriptFolder;
import io.github.wicrobotics.jitbrain.lang.ScriptReader;
import io.github.wicrobotics.jitbrain.mapping.CommandDef;
import io.github.wicrobotics.jitbrain.mapping.ConditionDef;
import io.github.wicrobotics.jitbrain.mapping.DeviceDef;
import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.mapping.MappingReader;
import io.github.wicrobotics.jitbrain.plan.Plan;
import io.github.wicrobotics.jitbrain.runtime.Action;
import io.github.wicrobotics.jitbrain.runtime.Clock;

/**
 * The robot's mechanisms and game actions on the desktop: the real classes and the real Mercurial
 * scheduler, with pretend motors and servos that write down what they are told, and a pretend clock.
 * Also checks that the files in assets/jitbrain agree with the Java they name.
 */
public class RobotTest {
    private static final File ASSETS = new File("src/main/assets/jitbrain");
    private static final double TICK = 0.02;

    private double now;
    private final Clock clock = () -> now;
    /** Everything the pretend hardware was told, as "0.30 elevator left power 1.00". */
    private final List<String> events = new ArrayList<>();
    private final Map<String, Double> velocity = new HashMap<>();
    private final Map<String, String> telemetryValues = new HashMap<>();
    private final List<String> messages = new ArrayList<>();

    /** The pretend Robot Configuration: name to device. */
    private final Map<String, Object> configuration = new TreeMap<>();
    private final Parts.Source map = new Parts.Source() {
        @Override
        public <T> T get(Class<T> type, String name) {
            Object device = configuration.get(name);
            return type.isInstance(device) ? type.cast(device) : null;
        }

        @Override
        public Collection<String> names(Class<?> type) {
            List<String> names = new ArrayList<>();
            for (Map.Entry<String, Object> entry : configuration.entrySet()) {
                if (type.isInstance(entry.getValue())) names.add(entry.getKey());
            }
            return names;
        }
    };
    private Telemetry telemetry;
    private Properties robotFile;

    private Intake intake;
    private Elevator elevator;
    private Sorter sorter;
    private Shooter shooter;
    private Midbrain midbrain;

    @Before
    public void setUp() throws Exception {
        Mercurial.initialiseThread();
        for (String name : new String[]{"intake left", "intake right"}) configuration.put(name, pretend(DcMotorEx.class, name));
        for (String name : new String[]{"elevator left", "elevator right"}) configuration.put(name, pretend(CRServo.class, name));
        configuration.put("sorter", pretend(Servo.class, "sorter"));
        configuration.put("flywheel", pretend(DcMotorEx.class, "flywheel"));
        telemetry = pretendTelemetry();
        robotFile = new Properties();
        robotFile.setProperty("hardware.missing", "stop");
    }

    private Settings settings() throws Exception {
        return new Settings(Settings.read(new File(ASSETS, Settings.FILE)), robotFile);
    }

    private void build() throws Exception {
        Settings settings = settings();
        intake = new Intake(map, telemetry, settings);
        elevator = new Elevator(map, telemetry, settings, clock);
        sorter = new Sorter(map, telemetry, settings, clock);
        shooter = new Shooter(map, telemetry, settings, clock);
        midbrain = new Midbrain(null, intake, elevator, sorter, shooter, settings, clock, messages::add);
        loops(2);
        events.clear();
    }

    /** One robot loop: the scheduler moves every mechanism on, then the clock advances. */
    private void loops(int count) {
        for (int i = 0; i < count; i++) {
            Mercurial.scheduler().poll();
            now += TICK;
        }
    }

    private double runUntilDone(Action action, double atMost) {
        double started = now;
        while (!action.isDone()) {
            loops(1);
            assertTrue("still running after " + atMost + " s: " + events, now - started < atMost);
        }
        loops(3);
        return now - started;
    }

    // ------------------------------------------------------------------ the files

    @Test
    public void theMappingFileAgreesWithTheJava() throws Exception {
        Mapping mapping = MappingReader.read(ScriptFolder.read(new File(ASSETS, "mapping.xml")), "mapping.xml");
        Map<String, Class<?>> classes = new HashMap<>();
        for (DeviceDef def : mapping.devices.values()) {
            if (def.isHardware()) continue;
            Class<?> type = Class.forName(def.className, false, getClass().getClassLoader());
            classes.put(def.id, type);
            if (!def.needs.isEmpty()) {
                // "needs" promises a constructor that takes exactly those devices
                Class<?>[] wanted = new Class<?>[def.needs.size()];
                for (int i = 0; i < wanted.length; i++) wanted[i] = classes.get(def.needs.get(i));
                assertNotNull(def.id, type.getConstructor(wanted));
            } else {
                boolean fromContext = false;
                for (Constructor<?> c : type.getConstructors()) {
                    fromContext |= c.getParameterTypes().length == 1
                            && c.getParameterTypes()[0].getName().equals("dev.frozenmilk.dairy.mercurial.ftc.Context");
                }
                assertTrue(def.className + " needs a constructor that takes the Mercurial Context", fromContext);
            }
        }
        classes.put("rgb", Servo.class);
        for (ConditionDef def : mapping.conditions.values()) {
            Method method = method(classes.get(def.device), def.method, 0);
            assertNotNull("condition " + def.name + ": no method " + def.method + "()", method);
            assertEquals("condition " + def.name, boolean.class, method.getReturnType());
        }
        for (CommandDef def : mapping.commands.values()) {
            assertNotNull("command " + def.name + ": no method " + def.method + " with " + def.params.size() + " parameter(s)",
                    method(classes.get(def.device), def.method, def.params.size()));
            if (def.cancel != null) {
                assertNotNull("command " + def.name + ": no method " + def.cancel + "()", method(classes.get(def.device), def.cancel, 0));
            }
        }
        // the four game actions the robot must have
        for (String word : new String[]{"shoot-pollen", "shoot-nectar", "drop-pollen", "drop-nectar"}) {
            assertTrue(word, mapping.commands.containsKey(word));
        }
    }

    private static Method method(Class<?> type, String name, int parameters) {
        for (Method m : type.getMethods()) {
            if (m.getName().equals(name) && m.getParameterTypes().length == parameters && Modifier.isPublic(m.getModifiers())) return m;
        }
        return null;
    }

    @Test
    public void everyShippedScriptIsValid() throws Exception {
        Mapping mapping = MappingReader.read(ScriptFolder.read(new File(ASSETS, "mapping.xml")), "mapping.xml");
        int scripts = 0;
        for (File file : ASSETS.listFiles()) {
            if (!file.getName().endsWith(".yaml")) continue;
            Plan plan = ScriptReader.read(ScriptFolder.read(file), file.getName(), mapping);
            assertTrue(file.getName() + ": " + plan.warnings, plan.warnings.isEmpty());
            scripts++;
        }
        assertTrue(scripts >= 2);
    }

    @Test
    public void aMisspelledSettingIsReported() throws Exception {
        robotFile.setProperty("shooter.tolerence-rpm", "50");
        assertEquals("[robot.properties: there is no setting called \"shooter.tolerence-rpm\". Did you mean \"shooter.tolerance-rpm\"?]",
                settings().warnings().toString());
        build();
        assertEquals("robot.properties: there is no setting called \"shooter.tolerence-rpm\". Did you mean \"shooter.tolerance-rpm\"?",
                telemetryValues.get("WARNING"));
        Mercurial.initialiseThread();
        robotFile.setProperty("intake.power", "fast");
        try {
            build();
            fail();
        } catch (IllegalArgumentException e) {
            assertEquals("robot.properties: intake.power is \"fast\", which is not a number.", e.getMessage());
        }
    }

    @Test
    public void aWrongHardwareNameSaysWhichSettingToChange() throws Exception {
        robotFile.setProperty("shooter.motors", "flywheel, -flywheel 2");
        try {
            build();
            fail();
        } catch (IllegalArgumentException e) {
            assertEquals("robot.properties, shooter.motors: the Robot Configuration has no motor called \"flywheel 2\"."
                    + " It has: [flywheel, intake left, intake right].", e.getMessage());
        }
        // "warn": the shooter works with the motor it did find
        Mercurial.initialiseThread();   // a clean scheduler, as at the next INIT
        robotFile.setProperty("hardware.missing", "warn");
        build();
        assertTrue(telemetryValues.get("WARNING"), telemetryValues.get("WARNING").contains("flywheel 2"));
        shooter.spinTo(3000);
        loops(2);
        assertEquals("[0.06 flywheel velocity 1400.00]", events.toString());
    }

    // ------------------------------------------------------------------ mechanisms

    @Test
    public void intake() throws Exception {
        build();
        intake.in();
        loops(3);
        intake.out();
        loops(3);
        intake.off();
        loops(3);
        // the right motor is listed with a minus: it is reversed once, then gets the same power
        // (a change of mode takes effect on the loop after it was asked for)
        assertEquals("[0.06 intake left power 1.00, 0.06 intake right power 1.00,"
                + " 0.12 intake left power -1.00, 0.12 intake right power -1.00,"
                + " 0.16 intake left power 0.00, 0.16 intake right power 0.00]", events.toString());
    }

    @Test
    public void elevatorMovesAreTimed() throws Exception {
        build();
        assertTrue(elevator.isDown());
        elevator.raise();
        assertTrue(elevator.isBusy());
        loops(20);
        assertFalse(elevator.isUp());
        loops(25);                       // 0.8 s up
        assertTrue(elevator.isUp());
        elevator.raise();                // already up: nothing happens
        loops(5);
        elevator.lower();
        loops(10);
        elevator.stop();                 // stopped half way: position no longer known
        loops(5);
        assertFalse(elevator.isUp() || elevator.isDown());
        elevator.lower();                // so "lower" runs in full again
        loops(40);
        assertTrue(elevator.isDown());
        assertEquals("[0.06 elevator left power 1.00, 0.06 elevator right power 1.00,"
                + " 0.86 elevator left power 0.00, 0.86 elevator right power 0.00,"      // 0.8 s up
                + " 1.06 elevator left power -1.00, 1.06 elevator right power -1.00,"
                + " 1.26 elevator left power 0.00, 1.26 elevator right power 0.00,"      // stopped by hand
                + " 1.36 elevator left power -1.00, 1.36 elevator right power -1.00,"
                + " 2.06 elevator left power 0.00, 2.06 elevator right power 0.00]", events.toString());   // 0.7 s down
    }

    @Test
    public void shooterReachesSpeed() throws Exception {
        build();
        shooter.spinTo(2500);
        loops(2);
        assertFalse(shooter.atSpeed());
        velocity.put("flywheel", 2450.0 * 28 / 60);   // within shooter.tolerance-rpm
        assertTrue(shooter.atSpeed());
        assertEquals(2450, shooter.rpm(), 0.01);
        velocity.put("flywheel", 2000.0 * 28 / 60);
        assertFalse(shooter.atSpeed());
        shooter.idle();
        loops(2);
        assertFalse(shooter.atSpeed());
        assertEquals("[0.06 flywheel velocity 1166.67, 0.08 flywheel power 0.00]", events.toString());
        assertEquals("idle", telemetryValues.get("Shooter"));
    }

    // ------------------------------------------------------------------ game actions

    @Test
    public void shootPollenTwice() throws Exception {
        build();
        double started = now;
        Action action = midbrain.shootPollen(2);
        loops(10);
        velocity.put("flywheel", 2500.0 * 28 / 60);   // the wheels get there after 0.2 s
        runUntilDone(action, 10);
        double took = now - started - 3 * TICK;       // runUntilDone adds three loops at the end

        assertEquals("[0.04 sorter position 0.25, 0.06 flywheel velocity 1166.67,"
                // the sorter needs 0.3 s; then up 0.8 s, 0.2 s pause, down 0.7 s
                + " 0.36 elevator left power 1.00, 0.36 elevator right power 1.00,"
                + " 1.16 elevator left power 0.00, 1.16 elevator right power 0.00,"
                + " 1.36 elevator left power -1.00, 1.36 elevator right power -1.00,"
                // the second piece goes up as soon as the elevator is down
                + " 2.06 elevator left power 1.00, 2.06 elevator right power 1.00,"
                + " 2.86 elevator left power 0.00, 2.86 elevator right power 0.00,"
                + " 3.06 elevator left power -1.00, 3.06 elevator right power -1.00,"
                // down again: flywheels off, elevator servos off
                + " 3.74 flywheel power 0.00,"
                + " 3.76 elevator left power 0.00, 3.76 elevator right power 0.00]", events.toString());
        assertEquals(3.70, took, 0.1);
        assertTrue(messages.toString(), messages.isEmpty());
    }

    @Test
    public void slowFlywheelsDoNotBlockTheShot() throws Exception {
        build();
        // the wheels never report the speed: after deliver.spin-up-max-seconds the piece goes anyway
        double took = runUntilDone(midbrain.shootNectar(1), 10);
        assertEquals(2.0 + 0.8 + 0.2 + 0.7, took, 0.15);
        assertTrue(events.toString(), events.contains("0.04 sorter position 0.75"));
        assertTrue(events.toString(), events.contains("0.06 flywheel velocity 1026.67"));   // 2200 rpm
        assertEquals(1, messages.size());
        assertTrue(messages.get(0), messages.get(0).startsWith("shoot-nectar: "));
    }

    @Test
    public void dropUsesTheDropSpeedOrTheIntake() throws Exception {
        build();
        velocity.put("flywheel", 800.0 * 28 / 60);
        runUntilDone(midbrain.dropPollen(1), 10);
        assertTrue(events.toString(), events.contains("0.06 flywheel velocity 373.33"));    // 800 rpm
        assertTrue(events.toString(), events.contains("0.36 elevator left power 1.00"));

        robotFile.setProperty("drop.via", "intake");
        now = 0;
        build();
        double took = runUntilDone(midbrain.dropNectar(2), 10);
        assertEquals("[0.04 sorter position 0.75,"
                + " 0.36 intake left power -1.00, 0.36 intake right power -1.00,"
                + " 1.54 intake left power 0.00, 1.54 intake right power 0.00]", events.toString());
        assertEquals(0.3 + 2 * 0.6, took, 0.15);
    }

    @Test
    public void cancellingStopsEverything() throws Exception {
        build();
        velocity.put("flywheel", 2500.0 * 28 / 60);
        Action action = midbrain.shootPollen(3);
        for (int i = 0; i < 30; i++) {               // a running step asks "done?" once per loop
            assertFalse(action.isDone());
            loops(1);
        }                                            // 0.6 s in: the elevator is on its way up
        assertTrue(events.toString(), elevator.isBusy());
        action.cancel();
        loops(5);
        assertTrue(events.toString(), action.isDone());
        assertFalse(events.toString(), elevator.isBusy());
        assertFalse(events.toString(), shooter.isSpinning());
        assertEquals("[0.04 sorter position 0.25, 0.06 flywheel velocity 1166.67,"
                + " 0.36 elevator left power 1.00, 0.36 elevator right power 1.00,"
                + " 0.64 flywheel power 0.00, 0.66 elevator left power 0.00, 0.66 elevator right power 0.00]", events.toString());
        loops(100);                                  // and nothing starts again afterwards
        assertEquals(events.toString(), 7, events.size());
    }

    @Test
    public void teleopStartsOneActionAtATime() throws Exception {
        build();
        velocity.put("flywheel", 2500.0 * 28 / 60);
        midbrain.deliver(Midbrain.Delivery.SHOOT_POLLEN);
        for (int i = 0; i < 20; i++) {
            midbrain.update();
            loops(1);
        }
        assertTrue(midbrain.isDelivering());
        assertEquals("shoot pollen", midbrain.status());
        midbrain.deliver(Midbrain.Delivery.DROP_NECTAR);   // a second button: the first action is stopped
        for (int i = 0; i < 200 && midbrain.isDelivering(); i++) {
            velocity.put("flywheel", 800.0 * 28 / 60);
            midbrain.update();
            loops(1);
        }
        assertFalse(midbrain.isDelivering());
        assertEquals(Sorter.NECTAR, sorter.selected());
        assertTrue(elevator.isDown());
        assertFalse(shooter.isSpinning());

        midbrain.toggleIntake();
        assertTrue(intake.isPullingIn());
        midbrain.reverseIntake(true);
        assertFalse(intake.isPullingIn());
        midbrain.reverseIntake(false);
        assertFalse(intake.isRunning());
        midbrain.stopEverything();
    }

    // ------------------------------------------------------------------ pretend hardware

    /** A motor or servo that writes down each new power, velocity or position it is given. */
    private <T extends HardwareDevice> T pretend(Class<T> type, final String name) {
        final Map<String, Object> last = new HashMap<>();
        InvocationHandler handler = (proxy, method, args) -> {
            String m = method.getName();
            if (m.equals("setPower") || m.equals("setVelocity") || m.equals("setPosition")) {
                String what = m.substring(3).toLowerCase(Locale.US);
                if (m.equals("setVelocity")) last.remove("power");
                if (m.equals("setPower")) last.remove("velocity");
                if (!args[0].equals(last.put(what, args[0]))) {
                    events.add(String.format(Locale.US, "%.2f %s %s %.2f", now, name, what, (Double) args[0]));
                }
                return null;
            }
            if (m.equals("getVelocity")) return velocity.containsKey(name) ? velocity.get(name) : 0.0;
            if (m.equals("getPower")) return last.containsKey("power") ? last.get("power") : 0.0;
            return standard(proxy, method, args, name);
        };
        return type.cast(Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{type}, handler));
    }

    private Telemetry pretendTelemetry() {
        final InvocationHandler[] handler = new InvocationHandler[1];
        handler[0] = (proxy, method, args) -> {
            if (method.getName().equals("addData") && args.length == 2) {
                final String caption = (String) args[0];
                telemetryValues.put(caption, String.valueOf(args[1]));
                return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Telemetry.Item.class}, (item, m, a) -> {
                    if (m.getName().equals("setValue") && a.length == 1) telemetryValues.put(caption, String.valueOf(a[0]));
                    return m.getReturnType() == Telemetry.Item.class ? item : standard(item, m, a, caption);
                });
            }
            return standard(proxy, method, args, "telemetry");
        };
        return (Telemetry) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Telemetry.class}, handler[0]);
    }

    /** What any pretend object answers to a question nobody prepared it for. */
    private static Object standard(Object proxy, Method method, Object[] args, String name) {
        switch (method.getName()) {
            case "toString": return name;
            case "hashCode": return System.identityHashCode(proxy);
            case "equals": return proxy == args[0];
            default:
        }
        Class<?> type = method.getReturnType();
        if (type == boolean.class) return false;
        if (type == double.class) return 0.0;
        if (type == float.class) return 0f;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        return null;
    }
}
