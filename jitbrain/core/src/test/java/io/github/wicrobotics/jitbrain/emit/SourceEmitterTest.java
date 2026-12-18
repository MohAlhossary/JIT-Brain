package io.github.wicrobotics.jitbrain.emit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import io.github.wicrobotics.jitbrain.TestFiles;
import io.github.wicrobotics.jitbrain.lang.ScriptReader;
import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.mapping.MappingReader;
import io.github.wicrobotics.jitbrain.plan.Plan;

public class SourceEmitterTest {
    private static final Mapping MAPPING = MappingReader.read(TestFiles.read("mapping.xml"), "mapping.xml");
    private static final Plan EXAMPLE = ScriptReader.read(TestFiles.read("example.yaml"), "example.yaml", MAPPING);

    private static void has(String source, String... lines) {
        for (String line : lines) assertTrue("expected this line:\n" + line + "\nin:\n" + source, source.contains(line));
    }

    @Test
    public void mercurialJava() {
        Emitter emitter = new MercurialJavaEmitter("org.firstinspires.ftc.teamcode.auto");
        assertEquals("BlueNear.java", emitter.fileName(EXAMPLE));
        String source = emitter.emit(EXAMPLE, MAPPING);
        has(source,
                "package org.firstinspires.ftc.teamcode.auto;",
                "import static io.github.wicrobotics.jitbrain.routine.Routine.points;",
                "import example.Shooter;",
                "import com.qualcomm.robotcore.hardware.Servo;",
                "public class BlueNear {",
                "    public static final MercurialFTC.RegisterableProgram blueNear = MercurialFTC.autonomous(ctx -> {",
                "        Drive drive = new Drive(ctx);",
                "        Servo rgb = ctx.hardwareMap().get(Servo.class, \"rgbIndicator\");",
                "        Routine routine = new Routine(\"Blue Near\", new Pose(56.0, 8.0, 90.0));",
                "        routine.path(\"path-1\", at(56.0, 8.0), at(61.9295, 111.4667),",
                "null, HeadingSpec.linear(90.0, 90.0, false));",
                "        Routine.Item drive2 = routine.follow(\"path-1\").id(\"drive\");   // line 13",
                "        Routine.Item spin = routine.command(\"spin-up\", \"shooter\").id(\"spin\")   // line 15\n"
                        + "                .does(() -> shooter.spinTo(2500.0)).doneWhen(() -> shooter.atSpeed()).cancel(() -> shooter.idle());",
                "routine.command(\"light\", \"rgb\")   // line 18\n                .does(() -> rgb.setPosition(0.611));",
                "                .does(() -> midbrain.shootPollen(2)).cancel(() -> midbrain.stopShooting());",
                "routine.goTo(56.0, 30.0, 90.0);",
                "        spin.startWith(drive2, 0.5);",
                ".atPath(\"path-1\", 0.8);",
                ".onlyWhen(() -> shooter.atSpeed()).startAfter(drive2).startAfter(spin).waitAtMost(2.0).runIfLate().runAtMost(3.0);",
                ".atTime(20.0);",
                "        MercurialBackend.run(ctx, routine, drive);",
                "    }).withName(\"Blue Near (static)\");");
        assertFalse(source, source.contains("(with "));
    }

    @Test
    public void mercurialKotlin() {
        Emitter emitter = new MercurialKotlinEmitter("org.firstinspires.ftc.teamcode.auto");
        assertEquals("BlueNear.kt", emitter.fileName(EXAMPLE));
        String source = emitter.emit(EXAMPLE, MAPPING);
        has(source,
                "package org.firstinspires.ftc.teamcode.auto\n",
                "import io.github.wicrobotics.jitbrain.routine.Routine.points\n",
                "val blueNear: MercurialFTC.RegisterableProgram = MercurialFTC.autonomous {",
                "    val drive = Drive(this)",
                "    val rgb = hardwareMap.get(Servo::class.java, \"rgbIndicator\")",
                "    val routine = Routine(\"Blue Near\", Pose(56.0, 8.0, 90.0))",
                "    val spin = routine.command(\"spin-up\", \"shooter\").id(\"spin\")   // line 15\n"
                        + "            .calls { shooter.spinTo(2500.0) }.doneWhen { shooter.atSpeed() }.cancel { shooter.idle() }\n",
                ".onlyWhen { shooter.atSpeed() }.startAfter(drive2).startAfter(spin).waitAtMost(2.0).runIfLate().runAtMost(3.0)\n",
                "    MercurialBackend.run(this, routine, drive)",
                "}.withName(\"Blue Near (static)\")");
        for (String line : source.split("\n")) assertFalse(line, !line.startsWith(" *") && line.trim().endsWith(";"));
    }

    @Test
    public void aDeviceBuiltFromOtherDevices() {
        String xml = TestFiles.read("mapping.xml").replace("<device id=\"midbrain\"", "<device needs=\"shooter\" id=\"midbrain\"");
        Mapping mapping = MappingReader.read(xml, "mapping.xml");
        Plan plan = ScriptReader.read(TestFiles.read("example.yaml"), "example.yaml", mapping);
        has(new MercurialJavaEmitter("p").emit(plan, mapping),
                "        Shooter shooter = new Shooter(ctx);",
                "        Midbrain midbrain = new Midbrain(shooter);");
        has(new MercurialKotlinEmitter("p").emit(plan, mapping), "    val midbrain = Midbrain(shooter)");

        try {
            MappingReader.read(xml.replace("needs=\"shooter\"", "needs=\"shoter rgb\""), "mapping.xml");
            org.junit.Assert.fail();
        } catch (io.github.wicrobotics.jitbrain.util.ScriptError e) {
            assertEquals(2, e.problems().size());
            assertTrue(e.problems().get(0).toString(), e.problems().get(0).toString().contains(
                    "needs names \"shoter\", which is not a device defined above this line. Did you mean \"shooter\"?"));
        }
    }

    @Test
    public void withoutMercurial() {
        String java = new PedroJavaEmitter("org.firstinspires.ftc.teamcode").emit(EXAMPLE, MAPPING);
        has(java,
                "@Autonomous(name = \"Blue Near (static)\")",
                "public class BlueNear extends LinearOpMode {",
                "    public void runOpMode() {",
                "        Drive drive = new Drive(hardwareMap);",
                "        Servo rgb = hardwareMap.get(Servo.class, \"rgbIndicator\");",
                "        FtcLoop.run(this, routine, drive, drive, shooter, midbrain);");
        assertFalse(java, java.contains("Mercurial"));

        String kotlin = new PedroKotlinEmitter("org.firstinspires.ftc.teamcode").emit(EXAMPLE, MAPPING);
        has(kotlin,
                "class BlueNear : LinearOpMode() {",
                "    override fun runOpMode() {",
                "        val drive = Drive(hardwareMap)",
                "        FtcLoop.run(this, routine, drive, drive, shooter, midbrain)");
    }

    @Test
    public void everyKindOfStepAndPath() {
        String script = "jitbrain: 1\nauto: 2 fast\ngroup: Blue\nthen: Cortex\nstart: {x: 0, y: 0, heading: 0}\n"
                + "paths:\n"
                + "  sweep:\n"
                + "    heading: {linear: [0, 90]}\n"
                + "    segments:\n"
                + "      - {to: [10, 0]}\n"
                + "      - {to: [20, 10], curve: [[20, 0]], heading: {facing: [0, 0], reverse: true}}\n"
                + "  back:\n"
                + "    to: [0, 0]\n"
                + "    through: [[10, 5]]\n"
                + "    heading:\n"
                + "      - {until: 0.5, heading: reverse-tangent}\n"
                + "      - {until: 1, heading: {constant: 0}}\n"
                + "steps:\n"
                + "  - together:\n"
                + "      - follow: {path: sweep, hold-end: false}\n"
                + "      - repeat:\n"
                + "          times: 2\n"
                + "          steps:\n"
                + "            - drop-pollen\n"
                + "            - wait: 250ms\n"
                + "    id: \"class\"\n"
                + "  - follow: back\n"
                + "  - translate: {forward: 5}\n"
                + "  - translate: {dx: -5}\n"
                + "  - rotate: {to: 90, tolerance: 1}\n"
                + "  - rotate: -90\n"
                + "  - hold: {x: 0, y: 0, heading: 0}\n"
                + "  - shoot-pollen:\n"
                + "    when: not jammed\n"
                + "    at-location: {x: 0, y: 0}\n"
                + "    before: last\n"
                + "  - log: \"said \\\"hi\\\"\"\n"
                + "  - stop\n"
                + "    id: last\n";
        Plan plan = ScriptReader.read(script.replace("  - stop\n    id", "  - stop:\n    id"), "all.yaml", MAPPING);
        String source = new MercurialJavaEmitter("p").emit(plan, MAPPING);
        has(source,
                "public class Auto2Fast {",
                "MercurialFTC.RegisterableProgram auto2Fast = ",
                "        routine.compound(\"sweep\", null, HeadingSpec.linear(0.0, 90.0, false),",
                "                segment(at(10.0, 0.0), null, null, HeadingSpec.tangent(false)),",
                "                segment(at(20.0, 10.0), points(20.0, 0.0), null, HeadingSpec.facing(at(0.0, 0.0), true)));",
                "                null, points(10.0, 5.0), HeadingSpec.piecewise(java.util.Arrays.asList("
                        + "new HeadingSpec.Piece(0.5, HeadingSpec.tangent(true)), new HeadingSpec.Piece(1.0, HeadingSpec.constant(0.0)))));",
                "        Routine.Item classStep = routine.together().id(\"class\");   // line 19",
                "            Routine.Item step2 = routine.follow(\"sweep\").holdEnd(false);   // line 20",
                "                Routine.Item step4 = routine.command(\"drop-pollen\", \"midbrain\")   // line 24",
                "                        .does(() -> midbrain.dropPollen());",
                "                Routine.Item step5 = routine.waitFor(0.25);   // line 25",
                "            routine.end();\n        routine.end();",
                "routine.translate(5.0, 0.0);",
                "routine.translateField(-5.0, 0.0);",
                "routine.rotateTo(90.0).tolerance(1.0);",
                "routine.rotateBy(-90.0);",
                "routine.hold(0.0, 0.0, 0.0);",
                "routine.log(\"said \\\"hi\\\"\");",
                "routine.stop().id(\"last\");",
                ".atPoint(0.0, 0.0, 3.0).onlyWhenNot(() -> shooter.isJammed());",
                "        step14.before(last);",
                "    }).withName(\"2 fast (static)\").withGroup(\"Blue\").withTransitionTarget(\"Cortex\");");
    }
}
