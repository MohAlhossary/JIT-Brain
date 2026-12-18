package io.github.wicrobotics.jitbrain.emit;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import io.github.wicrobotics.jitbrain.geometry.Point;
import io.github.wicrobotics.jitbrain.lang.Language;
import io.github.wicrobotics.jitbrain.mapping.CommandDef;
import io.github.wicrobotics.jitbrain.mapping.ConditionDef;
import io.github.wicrobotics.jitbrain.mapping.DeviceDef;
import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.mapping.ParamDef;
import io.github.wicrobotics.jitbrain.plan.Constraint;
import io.github.wicrobotics.jitbrain.plan.HeadingSpec;
import io.github.wicrobotics.jitbrain.plan.PathSpec;
import io.github.wicrobotics.jitbrain.plan.Plan;
import io.github.wicrobotics.jitbrain.plan.Step;
import io.github.wicrobotics.jitbrain.util.Names;

/**
 * Writes a plan as source code that uses {@link io.github.wicrobotics.jitbrain.routine.Routine}.
 * The four emitters ({@link MercurialJavaEmitter} and friends) are this class with a language and a
 * target chosen.
 *
 * The emitter cannot see the robot's classes, so it assumes two things and says so in the file it
 * writes: a device class is created with one argument (the Mercurial {@code Context}, or the
 * {@code HardwareMap} without Mercurial), and a {@code string} parameter is a Java String.
 */
public class SourceEmitter implements Emitter {
    public enum Dialect { JAVA, KOTLIN }

    public enum Target {
        /** A MercurialFTC program. */
        MERCURIAL,
        /** A plain FTC LinearOpMode: no Mercurial. */
        LOOP
    }

    private static final String ROOT = "io.github.wicrobotics.jitbrain";

    private final Dialect dialect;
    private final Target target;
    private final String packageName;

    // per emit() call
    private StringBuilder out;
    private Plan plan;
    private Mapping mapping;
    private Set<String> imports;
    private Map<Step, String> names;
    private Map<String, String> devices;

    public SourceEmitter(Dialect dialect, Target target, String packageName) {
        this.dialect = dialect;
        this.target = target;
        this.packageName = packageName;
    }

    private boolean kotlin() {
        return dialect == Dialect.KOTLIN;
    }

    @Override
    public String fileName(Plan plan) {
        return className(plan) + (kotlin() ? ".kt" : ".java");
    }

    /** "Blue Near" becomes BlueNear. */
    public static String className(Plan plan) {
        StringBuilder sb = new StringBuilder();
        boolean startOfWord = true;
        for (char c : plan.name.toCharArray()) {
            boolean usable = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
            if (usable) sb.append(startOfWord ? Character.toUpperCase(c) : c);
            startOfWord = !usable;
        }
        if (sb.length() == 0 || Character.isDigit(sb.charAt(0))) sb.insert(0, "Auto");
        return sb.toString();
    }

    @Override
    public synchronized String emit(Plan plan, Mapping mapping) {
        this.plan = plan;
        this.mapping = mapping;
        this.imports = new TreeSet<>();
        this.names = new LinkedHashMap<>();
        this.devices = new LinkedHashMap<>();
        this.out = new StringBuilder();

        nameDevices();
        nameSteps();
        String body = body();

        StringBuilder file = new StringBuilder();
        file.append("package ").append(packageName).append(end()).append("\n\n");
        for (String i : imports) {
            // Kotlin has no "import static"; a static method is imported like a class.
            file.append("import ").append(kotlin() ? i.replace("static ", "") : i).append(end()).append('\n');
        }
        file.append('\n').append(body);
        return file.toString();
    }

    // ------------------------------------------------------------------ the file

    private String body() {
        String cls = className(plan);
        String field = Character.toLowerCase(cls.charAt(0)) + cls.substring(1);
        String displayName = plan.name + " (static)";
        boolean mercurial = target == Target.MERCURIAL;

        imports.add(ROOT + ".geometry.Pose");
        imports.add(ROOT + ".routine.Routine");

        line(0, "/**");
        line(0, " * \"" + plan.name + "\" as " + (kotlin() ? "Kotlin" : "Java") + ": written by JIT Brain from " + plan.file
                + " and " + mapping.file + ".");
        line(0, " *");
        line(0, " * This file does what the script does, on the same engine, but reads nothing at INIT: no script,");
        line(0, " * no mapping file, no reflection. Edit it freely; running \"jitbrain emit\" again overwrites it.");
        line(0, " *");
        line(0, " * Written on two assumptions the emitter cannot check. If the file does not compile, look there:");
        line(0, " *  - each device class is created with one argument, the "
                + (mercurial ? "Mercurial Context" : "HardwareMap") + ";");
        line(0, " *  - a \"string\" parameter in the mapping file is a String in the method.");
        line(0, " */");

        int in;
        if (mercurial) {
            imports.add("dev.frozenmilk.dairy.mercurial.ftc.MercurialFTC");
            imports.add(ROOT + ".mercurial.MercurialBackend");
            if (kotlin()) {
                line(0, "val " + field + ": MercurialFTC.RegisterableProgram = MercurialFTC.autonomous {");
                in = 1;
            } else {
                line(0, "public class " + cls + " {");
                line(1, "public static final MercurialFTC.RegisterableProgram " + field + " = MercurialFTC.autonomous(ctx -> {");
                in = 2;
            }
        } else {
            imports.add("com.qualcomm.robotcore.eventloop.opmode.Autonomous");
            imports.add("com.qualcomm.robotcore.eventloop.opmode.LinearOpMode");
            imports.add(ROOT + ".ftc.FtcLoop");
            String annotation = "@Autonomous(name = " + quote(displayName)
                    + (plan.group != null ? ", group = " + quote(plan.group) : "")
                    + (plan.then != null ? ", preselectTeleOp = " + quote(plan.then) : "") + ")";
            line(0, annotation);
            if (kotlin()) {
                line(0, "class " + cls + " : LinearOpMode() {");
                line(1, "override fun runOpMode() {");
            } else {
                line(0, "public class " + cls + " extends LinearOpMode {");
                line(1, "@Override");
                line(1, "public void runOpMode() {");
            }
            in = 2;
        }

        devices(in, mercurial);
        line(in, declare("Routine", "routine", create("Routine") + "(" + quote(plan.name) + ", "
                + create("Pose") + "(" + num(plan.start.x) + ", " + num(plan.start.y) + ", " + num(plan.start.heading) + "))"));
        paths(in);

        out.append('\n');
        line(in, "// ---- steps, in the order of the script ----");
        for (Step step : plan.root.children) step(in, step);
        rules(in);

        out.append('\n');
        String drive = devices.containsKey("drive") ? "drive" : "null";
        if (mercurial) {
            line(in, "MercurialBackend.run(" + (kotlin() ? "this" : "ctx") + ", routine, " + drive + ")" + end());
            if (kotlin()) {
                line(in, "null   // no program to run next");
                out.append("}");
            } else {
                line(in, "return null;   // no program to run next");
                out.append("    })");
            }
            out.append(".withName(").append(quote(displayName)).append(")");
            if (plan.group != null) out.append(".withGroup(").append(quote(plan.group)).append(")");
            if (plan.then != null) out.append(".withTransitionTarget(").append(quote(plan.then)).append(")");
            out.append(end()).append('\n');
            if (!kotlin()) line(0, "}");
        } else {
            line(in, "FtcLoop.run(this, routine, " + drive + periodicDevices() + ")" + end());
            line(1, "}");
            line(0, "}");
        }
        return out.toString();
    }

    private void devices(int in, boolean mercurial) {
        if (mapping.devices.isEmpty()) return;
        line(in, "// ---- devices (from " + mapping.file + ") ----");
        for (DeviceDef def : mapping.devices.values()) {
            String var = devices.get(def.id);
            String hardwareMap = mercurial ? (kotlin() ? "hardwareMap" : "ctx.hardwareMap()") : "hardwareMap";
            if (def.isHardware()) {
                String type = def.kind.equals("servo") ? "Servo" : def.kind.equals("motor") ? "DcMotorEx" : "CRServo";
                imports.add("com.qualcomm.robotcore.hardware." + type);
                String get = hardwareMap + ".get(" + type + (kotlin() ? "::class.java" : ".class") + ", " + quote(def.config) + ")";
                line(in, declare(type, var, get));
            } else {
                String simple = def.className.substring(def.className.lastIndexOf('.') + 1).replace('$', '.');
                String pkg = def.className.contains(".") ? def.className.substring(0, def.className.lastIndexOf('.')) : "";
                if (!pkg.equals(packageName)) imports.add(def.className.replace('$', '.'));
                String argument = mercurial ? (kotlin() ? "this" : "ctx") : "hardwareMap";
                if (!def.needs.isEmpty()) {
                    // the mapping file says which devices this class is built from
                    StringBuilder listed = new StringBuilder();
                    for (String other : def.needs) listed.append(listed.length() > 0 ? ", " : "").append(devices.get(other));
                    argument = listed.toString();
                }
                line(in, declare(simple, var, create(simple) + "(" + argument + ")"));
            }
        }
        out.append('\n');
    }

    /** Devices passed to the loop runner, which updates those that ask for it once per loop. */
    private String periodicDevices() {
        StringBuilder sb = new StringBuilder();
        for (DeviceDef def : mapping.devices.values()) {
            if (!def.isHardware()) sb.append(", ").append(devices.get(def.id));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ paths

    private void paths(int in) {
        if (plan.paths.isEmpty()) return;
        out.append('\n');
        line(in, "// ---- paths: x and y in inches, headings in degrees ----");
        for (PathSpec path : plan.paths.values()) {
            if (path.isCompound()) {
                StringBuilder sb = new StringBuilder("routine.compound(" + quote(path.name) + ", " + point(path.from) + ", "
                        + heading(path.heading));
                for (PathSpec segment : path.segments) {
                    imports.add("static " + ROOT + ".routine.Routine.segment");
                    sb.append(",\n").append(indent(in + 2)).append("segment(").append(point(segment.to)).append(", ")
                            .append(points(segment.curve)).append(", ").append(points(segment.through)).append(", ")
                            .append(heading(segment.heading)).append(")");
                }
                line(in, sb + ")" + end());
            } else {
                line(in, "routine.path(" + quote(path.name) + ", " + point(path.from) + ", " + point(path.to) + ",");
                line(in + 2, points(path.curve) + ", " + points(path.through) + ", " + heading(path.heading) + ")" + end());
            }
        }
    }

    private String point(Point p) {
        if (p == null) return "null";
        imports.add("static " + ROOT + ".routine.Routine.at");
        return "at(" + num(p.x) + ", " + num(p.y) + ")";
    }

    private String points(List<Point> list) {
        if (list.isEmpty()) return "null";
        imports.add("static " + ROOT + ".routine.Routine.points");
        StringBuilder sb = new StringBuilder("points(");
        for (int i = 0; i < list.size(); i++) {
            sb.append(i > 0 ? ",  " : "").append(num(list.get(i).x)).append(", ").append(num(list.get(i).y));
        }
        return sb.append(')').toString();
    }

    private String heading(HeadingSpec h) {
        if (h == null) return "null";
        imports.add(ROOT + ".plan.HeadingSpec");
        switch (h.kind) {
            case CONSTANT:
                return "HeadingSpec.constant(" + num(h.from) + ")";
            case LINEAR:
                return "HeadingSpec.linear(" + num(h.from) + ", " + num(h.to) + ", " + h.reverse + ")";
            case FACING:
                return "HeadingSpec.facing(" + point(h.target) + ", " + h.reverse + ")";
            case PIECEWISE: {
                StringBuilder sb = new StringBuilder("HeadingSpec.piecewise(" + (kotlin() ? "listOf(" : "java.util.Arrays.asList("));
                for (int i = 0; i < h.pieces.size(); i++) {
                    HeadingSpec.Piece piece = h.pieces.get(i);
                    sb.append(i > 0 ? ", " : "").append(create("HeadingSpec.Piece")).append("(").append(num(piece.until))
                            .append(", ").append(heading(piece.heading)).append(")");
                }
                return sb.append("))").toString();
            }
            default:
                return "HeadingSpec.tangent(" + h.reverse + ")";
        }
    }

    // ------------------------------------------------------------------ steps

    private void step(int in, Step step) {
        String var = names.get(step);
        StringBuilder call = new StringBuilder("routine.");
        switch (step.kind) {
            case FOLLOW:
                call.append("follow(").append(quote((String) step.args.get("path"))).append(")");
                if (Boolean.FALSE.equals(step.args.get("hold-end"))) call.append(".holdEnd(false)");
                break;
            case GO_TO:
                call.append("goTo(").append(num(step.number("x"))).append(", ").append(num(step.number("y")));
                if (step.has("heading")) call.append(", ").append(num(step.number("heading")));
                call.append(")");
                break;
            case TRANSLATE:
                if (step.has("forward")) {
                    call.append("translate(").append(num(step.number("forward"))).append(", ").append(num(step.number("left"))).append(")");
                } else {
                    call.append("translateField(").append(num(step.number("dx"))).append(", ").append(num(step.number("dy"))).append(")");
                }
                break;
            case ROTATE:
                call.append(step.has("to") ? "rotateTo(" + num(step.number("to")) : "rotateBy(" + num(step.number("by"))).append(")");
                if (step.number("tolerance") != Language.DEFAULT_ROTATE_TOLERANCE) {
                    call.append(".tolerance(").append(num(step.number("tolerance"))).append(")");
                }
                break;
            case HOLD:
                call.append("hold(");
                if (step.has("x")) {
                    call.append(num(step.number("x"))).append(", ").append(num(step.number("y"))).append(", ").append(num(step.number("heading")));
                }
                call.append(")");
                break;
            case STOP:
                call.append("stop()");
                break;
            case WAIT:
                call.append("waitFor(").append(num(step.number("seconds"))).append(")");
                break;
            case LOG:
                call.append("log(").append(quote((String) step.args.get("text"))).append(")");
                break;
            case TOGETHER:
                call.append("together()");
                break;
            case IN_ORDER:
                call.append("inOrder()");
                break;
            default:
                call.append("command(").append(quote(step.command)).append(", ")
                        .append(quote(mapping.commands.get(step.command).device)).append(")");
        }
        if (step.idGiven) call.append(".id(").append(quote(step.id)).append(")");
        String comment = step.line > 0 ? "   // line " + step.line : "";
        if (step.kind == Step.Kind.COMMAND) {
            // what the command does goes on a line of its own
            String first = declare("Routine.Item", var, call.toString());
            line(in, first.substring(0, first.length() - end().length()) + comment);
            line(in + 2, whatItDoes(step) + end());
        } else {
            line(in, declare("Routine.Item", var, call.toString()) + comment);
        }
        if (step.isBlock()) {
            for (Step child : step.children) step(in + 1, child);
            line(in, "routine.end()" + end());
        }
    }

    private String whatItDoes(Step step) {
        CommandDef def = mapping.commands.get(step.command);
        StringBuilder call = new StringBuilder();
        StringBuilder invoke = new StringBuilder(devices.get(def.device)).append('.').append(def.method).append('(');
        for (int i = 0; i < def.params.size(); i++) {
            ParamDef param = def.params.get(i);
            Object value = step.args.get(param.name);
            String literal;
            if (value instanceof String) literal = quote((String) value);
            else if (param.type.equals("double")) literal = num(((Number) value).doubleValue());
            else literal = String.valueOf(value);
            invoke.append(i > 0 ? ", " : "").append(literal);
        }
        invoke.append(')');
        // Java picks does(Supplier) or does(Runnable) by whether the method returns something;
        // Kotlin cannot choose, so it uses the one name that takes both.
        call.append(kotlin() ? ".calls " : ".does(").append(lambda(invoke.toString())).append(kotlin() ? "" : ")");
        if (def.doneWhen != null) call.append(method("doneWhen", conditionCall(def.doneWhen)));
        if (def.cancel != null) call.append(method("cancel", devices.get(def.device) + "." + def.cancel + "()"));
        return call.toString();
    }

    private String conditionCall(String condition) {
        ConditionDef def = mapping.conditions.get(condition);
        return devices.get(def.device) + "." + def.method + "()";
    }

    /** {@code .name(() -> body)} in Java, {@code .name { body }} in Kotlin. */
    private String method(String name, String body) {
        return kotlin() ? "." + name + " " + lambda(body) : "." + name + "(" + lambda(body) + ")";
    }

    private String lambda(String body) {
        return kotlin() ? "{ " + body + " }" : "() -> " + body;
    }

    // ------------------------------------------------------------------ when each step starts

    private void rules(int in) {
        List<String> lines = new ArrayList<>();
        for (Step step : plan.steps) {
            if (step == plan.root) continue;
            // A step that kept its place in the default order can only have been given extra steps to
            // wait for by their "before": written that way round, so the default order is kept here too.
            boolean keptDefaultOrder = false;
            for (Constraint c : step.constraints) keptDefaultOrder |= c.implicit && c instanceof Constraint.After;
            StringBuilder sb = new StringBuilder();
            for (Constraint c : step.constraints) {
                if (c.implicit) continue;
                if (c instanceof Constraint.After && keptDefaultOrder) {
                    lines.add(names.get(((Constraint.After) c).step) + ".before(" + names.get(step) + ")" + end());
                } else if (c instanceof Constraint.After) {
                    Constraint.After after = (Constraint.After) c;
                    sb.append(".startAfter(").append(names.get(after.step)).append(delay(after.delay)).append(")");
                } else if (c instanceof Constraint.With) {
                    Constraint.With with = (Constraint.With) c;
                    sb.append(".startWith(").append(names.get(with.step)).append(delay(with.delay)).append(")");
                } else if (c instanceof Constraint.AtTime) {
                    sb.append(".atTime(").append(num(((Constraint.AtTime) c).seconds)).append(")");
                } else if (c instanceof Constraint.AtLocation) {
                    Constraint.AtLocation at = (Constraint.AtLocation) c;
                    if (at.path != null) sb.append(".atPath(").append(quote(at.path)).append(", ").append(num(at.progress)).append(")");
                    else sb.append(".atPoint(").append(num(at.x)).append(", ").append(num(at.y)).append(", ").append(num(at.within)).append(")");
                } else {
                    Constraint.When when = (Constraint.When) c;
                    sb.append(method(when.negate ? "onlyWhenNot" : "onlyWhen", conditionCall(when.condition)));
                }
            }
            if (step.waitAtMost >= 0) sb.append(".waitAtMost(").append(num(step.waitAtMost)).append(")");
            if (step.runIfLate) sb.append(".runIfLate()");
            if (step.runAtMost >= 0) sb.append(".runAtMost(").append(num(step.runAtMost)).append(")");
            if (sb.length() > 0) lines.add(names.get(step) + sb + end());
        }
        if (lines.isEmpty()) return;
        out.append('\n');
        line(in, "// ---- when each step starts, and its limits ----");
        line(in, "// A step not listed here starts when the step above it has finished (inside together(): at once).");
        for (String l : lines) line(in, l);
    }

    private String delay(double seconds) {
        return seconds == 0 ? "" : ", " + num(seconds);
    }

    // ------------------------------------------------------------------ names

    private void nameDevices() {
        Set<String> used = new HashSet<>();
        used.add("routine");
        used.add("ctx");
        for (DeviceDef def : mapping.devices.values()) devices.put(def.id, unique(identifier(def.id), used));
    }

    private void nameSteps() {
        Set<String> used = new HashSet<>(devices.values());
        used.add("routine");
        used.add("ctx");
        for (Step step : plan.steps) {
            if (step == plan.root) continue;
            String base = step.idGiven ? identifier(step.id) : "step" + step.index;
            names.put(step, unique(base, used));
        }
    }

    private static final Set<String> KEYWORDS = new HashSet<>(java.util.Arrays.asList(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const", "continue",
            "default", "do", "double", "else", "enum", "extends", "final", "finally", "float", "for", "goto", "if",
            "implements", "import", "instanceof", "int", "interface", "long", "native", "new", "package", "private",
            "protected", "public", "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
            "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false", "null",
            "val", "var", "fun", "object", "when", "is", "in", "as", "typealias", "it"));

    private static String identifier(String id) {
        StringBuilder sb = new StringBuilder();
        for (char c : id.toCharArray()) sb.append(Character.isLetterOrDigit(c) ? c : '-');
        String camel = Names.camel(sb.toString().replaceAll("-+", "-").replaceAll("^-|-$", ""));
        if (camel.isEmpty() || Character.isDigit(camel.charAt(0))) camel = "step" + camel;
        return KEYWORDS.contains(camel) ? camel + "Step" : camel;
    }

    private static String unique(String base, Set<String> used) {
        String name = base;
        for (int n = 2; !used.add(name); n++) name = base + n;
        return name;
    }

    // ------------------------------------------------------------------ syntax

    private String end() {
        return kotlin() ? "" : ";";
    }

    private String create(String type) {
        return kotlin() ? type : "new " + type;
    }

    private String declare(String type, String name, String value) {
        return (kotlin() ? "val " + name : type + " " + name) + " = " + value + end();
    }

    /** A number that both Java and Kotlin read as a double. */
    private static String num(double value) {
        if (value == Math.rint(value) && Math.abs(value) < 1e15) return String.valueOf((long) value) + ".0";
        return String.valueOf(value);
    }

    private String quote(String text) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c == '$' && kotlin()) sb.append("\\$");
            else if (c == '\n') sb.append("\\n");
            else sb.append(c);
        }
        return sb.append('"').toString();
    }

    private static String indent(int level) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < level; i++) sb.append("    ");
        return sb.toString();
    }

    private void line(int level, String text) {
        out.append(indent(level)).append(text).append('\n');
    }
}
