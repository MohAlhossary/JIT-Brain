package io.github.wicrobotics.jitbrain.lang;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.wicrobotics.jitbrain.geometry.Point;
import io.github.wicrobotics.jitbrain.geometry.Pose;
import io.github.wicrobotics.jitbrain.mapping.CommandDef;
import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.mapping.MappingReader;
import io.github.wicrobotics.jitbrain.mapping.ParamDef;
import io.github.wicrobotics.jitbrain.plan.Constraint;
import io.github.wicrobotics.jitbrain.plan.HeadingSpec;
import io.github.wicrobotics.jitbrain.plan.PathSpec;
import io.github.wicrobotics.jitbrain.plan.Plan;
import io.github.wicrobotics.jitbrain.plan.Step;
import io.github.wicrobotics.jitbrain.util.Names;
import io.github.wicrobotics.jitbrain.util.Problems;
import io.github.wicrobotics.jitbrain.util.ScriptError;
import io.github.wicrobotics.jitbrain.yaml.YNode;
import io.github.wicrobotics.jitbrain.yaml.YamlParser;

/**
 * Reads a script and checks it against a mapping file, producing a {@link Plan}.
 * All mistakes are collected and reported together, each with its line number and, where possible,
 * a suggestion. LANGUAGE.md is the reference for everything this class accepts.
 */
public final class ScriptReader {
    private final Problems problems;
    private final Mapping mapping;
    private final Plan plan = new Plan();

    /** Ids visible in one place: the whole script, or one pass of a repeat. */
    private static final class Scope {
        final Scope outer;
        final Map<String, Step> ids = new HashMap<>();

        Scope(Scope outer) {
            this.outer = outer;
        }

        Step find(String id) {
            for (Scope s = this; s != null; s = s.outer) {
                Step step = s.ids.get(id);
                if (step != null) return step;
            }
            return null;
        }
    }

    /** A reference to another step that is resolved once every step has been read. */
    private static final class PendingRef {
        final Step owner;
        final Scope scope;
        final String key;
        final String id;
        final double delay;
        final int line;

        PendingRef(Step owner, Scope scope, String key, String id, double delay, int line) {
            this.owner = owner;
            this.scope = scope;
            this.key = key;
            this.id = id;
            this.delay = delay;
            this.line = line;
        }
    }

    private final List<PendingRef> pending = new ArrayList<>();
    private final Set<String> allIds = new HashSet<>();
    /** Ids as written in the script, including those inside repeats. */
    private final Set<String> writtenIds = new HashSet<>();
    /** Steps whose own modifiers say when they start, so the default order does not apply to them. */
    private final Set<Step> ownTiming = new HashSet<>();
    private final Set<String> followedPaths = new HashSet<>();
    private final Scope global = new Scope(null);

    private ScriptReader(String file, Mapping mapping) {
        this.problems = new Problems(file);
        this.mapping = mapping;
    }

    /**
     * @param mapping the robot's mapping, or null to check only the language itself
     *                (unknown commands and conditions are then accepted as they are)
     * @throws ScriptError listing every problem found
     */
    public static Plan read(String yaml, String file, Mapping mapping) {
        ScriptReader reader = new ScriptReader(file, mapping);
        reader.readAll(YamlParser.parse(yaml, file));
        reader.problems.throwIfErrors();
        reader.plan.warnings.addAll(reader.problems.warnings());
        return reader.plan;
    }

    // ------------------------------------------------------------------ top level

    private void readAll(YNode root) {
        plan.file = problems.file();
        if (!root.isMap()) {
            problems.error(root.line, "a script must be made of \"key: value\" lines, starting with \"jitbrain: "
                    + Language.VERSION + "\".");
            return;
        }
        for (String key : root.entries().keySet()) {
            if (!Language.SCRIPT_KEYS.contains(key)) {
                problems.error(root.keyLine(key), "unknown section \"" + key + "\".",
                        Names.didYouMean(key, Language.SCRIPT_KEYS));
            }
        }

        YNode version = root.get("jitbrain");
        if (version == null) {
            problems.error(root.line, "the script must say which language version it uses.",
                    "Add \"jitbrain: " + Language.VERSION + "\" as the first line.");
        } else if (!version.isNumber() || version.number() != Language.VERSION) {
            problems.error(version.line, "this script is for language version " + version.describe()
                    + ", but this JIT Brain reads version " + Language.VERSION + ".");
        }

        plan.name = text(root, "auto", defaultName(problems.file()));
        plan.group = text(root, "group", null);
        plan.then = text(root, "then", null);

        YNode start = root.get("start");
        if (start == null) {
            problems.error(root.line, "the script must say where the robot starts.",
                    "Add \"start: {x: 0, y: 0, heading: 0}\" with the real values.");
        } else if (checkMap(start, "\"start\"", Language.POSE_KEYS)) {
            Double x = requiredNumber(start, "x", "\"start\"");
            Double y = requiredNumber(start, "y", "\"start\"");
            Double heading = requiredNumber(start, "heading", "\"start\"");
            if (x != null && y != null && heading != null) plan.start = new Pose(x, y, heading);
        }

        YNode points = root.get("points");
        if (points != null && !points.isNull()) {
            if (!points.isMap()) {
                problems.error(points.line, "\"points\" must be a list of \"name: {x: .., y: ..}\" lines.");
            } else {
                for (Map.Entry<String, YNode> e : points.entries().entrySet()) {
                    int line = points.keyLine(e.getKey());
                    if (!Names.isName(e.getKey())) {
                        problems.error(line, "\"" + e.getKey() + "\" is not a valid point name.", NAME_RULE);
                        continue;
                    }
                    Point p = point(e.getValue(), "the point \"" + e.getKey() + "\"", false);
                    if (p != null) plan.points.put(e.getKey(), p);
                }
            }
        }

        YNode paths = root.get("paths");
        if (paths != null && !paths.isNull()) {
            if (!paths.isMap()) {
                problems.error(paths.line, "\"paths\" must be a list of named paths.");
            } else {
                for (Map.Entry<String, YNode> e : paths.entries().entrySet()) {
                    int line = paths.keyLine(e.getKey());
                    if (!Names.isName(e.getKey())) {
                        problems.error(line, "\"" + e.getKey() + "\" is not a valid path name.", NAME_RULE);
                        continue;
                    }
                    PathSpec path = path(e.getKey(), e.getValue(), line);
                    if (path != null) plan.paths.put(e.getKey(), path);
                }
            }
        }

        Step rootStep = new Step();
        rootStep.id = "steps";
        rootStep.command = "steps";
        rootStep.kind = Step.Kind.IN_ORDER;
        plan.root = rootStep;
        YNode steps = root.get("steps");
        if (steps == null) {
            problems.error(root.line, "the script has no \"steps:\" section.",
                    "Add \"steps:\" and a list of steps under it.");
        } else {
            rootStep.line = root.keyLine("steps");
            if (steps.isNull()) {
                problems.warning(rootStep.line, "\"steps:\" is empty, so this autonomous does nothing.", null);
            } else {
                readBlock(rootStep, steps, global, "");
            }
        }

        number(rootStep);
        resolveReferences();
        addDefaultOrder(rootStep);
        if (!problems.hasErrors()) {
            checkLocations();
            checkCycles();
            checkSameMoment();
        }
    }

    private static String defaultName(String file) {
        if (file == null) return "JIT Brain";
        String name = file.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    // ------------------------------------------------------------------ paths

    private PathSpec path(String name, YNode node, int line) {
        String what = name == null ? "this segment" : "the path \"" + name + "\"";
        if (!node.isMap()) {
            problems.error(line, what + " must have \"to:\" under it (and optionally from, curve, through, heading).");
            return null;
        }
        if (!checkKeys(node, what, Language.PATH_KEYS)) return null;

        HeadingSpec heading = null;
        if (node.has("heading")) {
            heading = heading(node.get("heading"), true);
            if (heading == null) return null;
        }
        Point from = null;
        if (node.has("from")) {
            from = point(node.get("from"), "\"from\"", true);
            if (from == null) return null;
        }

        if (node.has("segments")) {
            for (String key : Arrays.asList("to", "curve", "through")) {
                if (node.has(key)) {
                    problems.error(node.keyLine(key), what + " has \"segments\", so \"" + key
                            + "\" belongs inside a segment.");
                    return null;
                }
            }
            YNode segments = node.get("segments");
            if (!segments.isList() || segments.items().isEmpty()) {
                problems.error(segments.line, "\"segments\" must be a list with at least one segment.");
                return null;
            }
            List<PathSpec> parts = new ArrayList<>();
            for (YNode item : segments.items()) {
                PathSpec part = path(null, item, item.line);
                if (part == null) return null;
                if (part.from != null && !parts.isEmpty()) {
                    problems.error(item.line, "only the first segment may have \"from\"; "
                            + "the others start where the one before ends.");
                    return null;
                }
                parts.add(part);
            }
            if (from == null) from = parts.get(0).from;
            return new PathSpec(name, line, from, parts.get(parts.size() - 1).to, null, null, heading, parts);
        }

        if (!node.has("to")) {
            problems.error(line, what + " needs \"to:\", the point where it ends.", "For example: to: {x: 60, y: 110}");
            return null;
        }
        Point to = point(node.get("to"), "\"to\"", true);
        List<Point> curve = node.has("curve") ? pointList(node.get("curve"), "curve") : null;
        List<Point> through = node.has("through") ? pointList(node.get("through"), "through") : null;
        if (to == null || (node.has("curve") && curve == null) || (node.has("through") && through == null)) return null;
        if (curve != null && !curve.isEmpty() && through != null && !through.isEmpty()) {
            problems.error(node.keyLine("through"), what + " has both \"curve\" and \"through\".",
                    "Keep only one of them.");
            return null;
        }
        if (heading == null) heading = HeadingSpec.tangent(false);
        return new PathSpec(name, line, from, to, curve, through, heading, null);
    }

    /** A list of points, or null (after reporting) when something in it is wrong. */
    private List<Point> pointList(YNode node, String what) {
        List<Point> out = new ArrayList<>();
        if (node.isNull()) return out;
        if (!node.isList()) {
            problems.error(node.line, "\"" + what + "\" must be a list of points.",
                    "For example: " + what + ": [[50, 60], [104, 12]]");
            return null;
        }
        for (YNode item : node.items()) {
            Point p = point(item, "a point in \"" + what + "\"", true);
            if (p == null) return null;
            out.add(p);
        }
        return out;
    }

    /** A point written as {x, y}, as [x, y] or, when allowed, as the name of an entry in "points". */
    private Point point(YNode node, String what, boolean allowName) {
        if (node.isMap()) {
            if (!checkMap(node, what, Language.POINT_KEYS)) return null;
            Double x = requiredNumber(node, "x", what);
            Double y = requiredNumber(node, "y", what);
            return x == null || y == null ? null : new Point(x, y);
        }
        if (node.isList()) {
            List<YNode> items = node.items();
            if (items.size() == 2 && items.get(0).isNumber() && items.get(1).isNumber()) {
                return new Point(items.get(0).number(), items.get(1).number());
            }
            problems.error(node.line, what + " must have exactly two numbers: [x, y].");
            return null;
        }
        if (node.isScalar() && allowName && !node.isNumber()) {
            Point p = plan.points.get(node.text);
            if (p == null) {
                problems.error(node.line, "there is no point called \"" + node.text + "\" in the \"points\" section.",
                        Names.didYouMean(node.text, plan.points.keySet()));
            }
            return p;
        }
        problems.error(node.line, what + " must be a point: {x: .., y: ..}"
                + (allowName ? " or the name of a point." : "."));
        return null;
    }

    private HeadingSpec heading(YNode node, boolean allowPieces) {
        if (node.isScalar()) {
            if (node.text.equals("tangent")) return HeadingSpec.tangent(false);
            if (node.text.equals("reverse-tangent")) return HeadingSpec.tangent(true);
            problems.error(node.line, "unknown heading \"" + node.text + "\".", HEADING_HINT);
            return null;
        }
        if (node.isList()) {
            if (!allowPieces) {
                problems.error(node.line, "a piece of a heading cannot itself be split into pieces.");
                return null;
            }
            List<HeadingSpec.Piece> pieces = new ArrayList<>();
            double previous = 0;
            for (YNode item : node.items()) {
                if (!item.isMap()) {
                    problems.error(item.line, "each heading piece needs \"until:\" and \"heading:\".",
                            "For example: - {until: 0.5, heading: {constant: 90}}");
                    return null;
                }
                if (!checkMap(item, "a heading piece", Language.HEADING_PIECE_KEYS)) return null;
                Double until = requiredNumber(item, "until", "a heading piece");
                YNode h = item.get("heading");
                if (h == null) {
                    problems.error(item.line, "this heading piece has no \"heading:\".");
                    return null;
                }
                HeadingSpec piece = heading(h, false);
                if (until == null || piece == null) return null;
                if (until <= previous || until > 1) {
                    problems.error(item.keyLine("until"), "\"until\" must grow from piece to piece and end at 1 "
                            + "(here " + trim(until) + " follows " + trim(previous) + ").");
                    return null;
                }
                previous = until;
                pieces.add(new HeadingSpec.Piece(until, piece));
            }
            if (pieces.isEmpty()) {
                problems.error(node.line, "a heading list needs at least one piece.");
                return null;
            }
            if (previous < 1) {
                problems.error(node.line, "the last heading piece must have \"until: 1\" so the whole path is covered.");
                return null;
            }
            return HeadingSpec.piecewise(pieces);
        }
        if (!node.isMap()) {
            problems.error(node.line, "\"heading\" is empty.", HEADING_HINT);
            return null;
        }
        if (!checkKeys(node, "\"heading\"", Language.SIMPLE_HEADING_KEYS)) return null;
        boolean reverse = false;
        if (node.has("reverse")) {
            YNode r = node.get("reverse");
            if (!r.isBoolean()) {
                problems.error(r.line, "\"reverse\" must be true or false.");
                return null;
            }
            reverse = r.bool();
        }
        int kinds = 0;
        for (String k : Arrays.asList("tangent", "constant", "linear", "facing")) if (node.has(k)) kinds++;
        if (kinds != 1) {
            problems.error(node.line, "a heading needs exactly one of: tangent, constant, linear, facing.", HEADING_HINT);
            return null;
        }
        if (node.has("tangent")) {
            YNode t = node.get("tangent");
            if (t.isBoolean() && t.bool()) return HeadingSpec.tangent(reverse);
            if (t.isScalar() && t.text.equals("forward")) return HeadingSpec.tangent(reverse);
            if (t.isScalar() && t.text.equals("reverse")) return HeadingSpec.tangent(true);
            problems.error(t.line, "write \"heading: tangent\" or \"heading: reverse-tangent\".");
            return null;
        }
        if (node.has("constant")) {
            YNode c = node.get("constant");
            if (!c.isNumber()) {
                problems.error(c.line, "\"constant\" must be a heading in degrees, such as 90.");
                return null;
            }
            if (reverse) {
                problems.error(node.keyLine("reverse"), "\"reverse\" has no meaning for a constant heading.");
                return null;
            }
            return HeadingSpec.constant(c.number());
        }
        if (node.has("linear")) {
            YNode l = node.get("linear");
            if (!l.isList() || l.items().size() != 2 || !l.items().get(0).isNumber() || !l.items().get(1).isNumber()) {
                problems.error(l.line, "\"linear\" must be two headings in degrees: [from, to].",
                        "For example: linear: [90, 180]");
                return null;
            }
            return HeadingSpec.linear(l.items().get(0).number(), l.items().get(1).number(), reverse);
        }
        Point target = point(node.get("facing"), "\"facing\"", true);
        return target == null ? null : HeadingSpec.facing(target, reverse);
    }

    private static final String HEADING_HINT =
            "Use tangent, reverse-tangent, {constant: 90}, {linear: [90, 180]} or {facing: {x: 72, y: 130}}.";

    // ------------------------------------------------------------------ steps

    /** Reads the list under a block. {@code pass} is "" or a suffix such as "#2" inside a repeat. */
    private void readBlock(Step block, YNode list, Scope scope, String pass) {
        if (!list.isList()) {
            problems.error(list.line > 0 ? list.line : block.line,
                    "\"" + block.command + "\" needs a list of steps, each starting with a dash.",
                    "For example: \"- follow: path-1\".");
            return;
        }
        for (YNode item : list.items()) {
            Step step = readStep(item, scope, pass);
            if (step != null) {
                step.parent = block;
                block.children.add(step);
            }
        }
    }

    private Step readStep(YNode item, Scope scope, String pass) {
        String command = null;
        YNode value = null;
        if (item.isScalar()) {
            // "- stop" is accepted as a short form of "- stop:"
            command = item.text;
            value = YNode.nothing(item.line);
            if (!isCommand(command)) {
                problems.error(item.line, "unknown command \"" + command + "\".", commandHint(command));
                return null;
            }
        } else if (item.isMap()) {
            for (Map.Entry<String, YNode> e : item.entries().entrySet()) {
                String key = e.getKey();
                if (Language.STEP_RULE_KEYS.contains(key)) continue;
                if (!isCommand(key)) {
                    problems.error(item.keyLine(key), "unknown command \"" + key + "\".", commandHint(key));
                    return null;
                }
                if (command != null) {
                    problems.error(item.keyLine(key), "a step can have only one command, but this one has \""
                            + command + "\" and \"" + key + "\".",
                            "Start a new step with a dash before \"" + key + "\".");
                    return null;
                }
                command = key;
                value = e.getValue();
            }
            if (command == null) {
                problems.error(item.line, "this step has no command.", "A step looks like \"- follow: path-1\".");
                return null;
            }
        } else {
            problems.error(item.line, "a step must be a command, such as \"- follow: path-1\".");
            return null;
        }

        Step step = new Step();
        step.command = command;
        step.line = item.isMap() ? item.keyLine(command) : item.line;

        switch (command) {
            case "follow": step.kind = Step.Kind.FOLLOW; break;
            case "go-to": step.kind = Step.Kind.GO_TO; break;
            case "translate": step.kind = Step.Kind.TRANSLATE; break;
            case "rotate": step.kind = Step.Kind.ROTATE; break;
            case "hold": step.kind = Step.Kind.HOLD; break;
            case "stop": step.kind = Step.Kind.STOP; break;
            case "wait": step.kind = Step.Kind.WAIT; break;
            case "log": step.kind = Step.Kind.LOG; break;
            case "together": step.kind = Step.Kind.TOGETHER; break;
            case "in-order": case "repeat": step.kind = Step.Kind.IN_ORDER; break;
            default: step.kind = Step.Kind.COMMAND;
        }

        if (item.isMap()) readModifiers(step, item, scope, pass);

        switch (step.kind) {
            case TOGETHER:
                readBlock(step, value, scope, pass);
                break;
            case IN_ORDER:
                if (command.equals("repeat")) readRepeat(step, value, scope, pass);
                else readBlock(step, value, scope, pass);
                break;
            case COMMAND:
                readExtensionArgs(step, value);
                break;
            default:
                readCoreArgs(step, value);
        }
        if (step.kind.isDrive()) {
            step.device = Step.DRIVE;
            step.takesTime = step.kind != Step.Kind.HOLD && step.kind != Step.Kind.STOP;
            if (mapping != null && mapping.drive() == null) {
                problems.error(step.line, "\"" + command + "\" moves the robot, but the mapping file has no <drive>.",
                        "Add <drive class=\"...\"/> to " + mapping.file + ".");
            }
        } else if (step.kind == Step.Kind.WAIT) {
            step.takesTime = true;
        }
        return step;
    }

    private void readRepeat(Step step, YNode value, Scope scope, String pass) {
        if (!value.isMap()) {
            problems.error(step.line, "\"repeat\" needs \"times:\" and \"steps:\" under it.",
                    "For example: repeat: {times: 3, steps: [shoot-pollen]}");
            return;
        }
        if (!checkMap(value, "\"repeat\"", Language.REPEAT_KEYS)) return;
        YNode times = value.get("times");
        YNode steps = value.get("steps");
        if (times == null || !times.isNumber() || times.number() != Math.rint(times.number())
                || times.number() < 1 || times.number() > 100) {
            problems.error(times == null ? step.line : times.line, "\"times\" must be a whole number from 1 to 100.");
            return;
        }
        if (steps == null) {
            problems.error(step.line, "\"repeat\" has no \"steps:\".");
            return;
        }
        int n = (int) times.number();
        step.args.put("times", n);
        for (int k = 1; k <= n; k++) {
            int errorsBefore = problems.errors().size();
            // Each pass has its own ids, so "start-after: x" inside the body means "x of this pass".
            readBlock(step, steps, new Scope(scope), n == 1 ? pass : pass + "#" + k);
            if (problems.errors().size() > errorsBefore) return;   // report the body's mistakes once, not n times
        }
    }

    private boolean isCommand(String word) {
        if (Language.CORE_COMMAND_KEYS.contains(word)) return true;
        if (mapping == null) return Names.isName(word) && !Language.RESERVED_KEYS.contains(word);
        return mapping.commands.containsKey(word);
    }

    private String commandHint(String word) {
        Set<String> known = new LinkedHashSet<>(Language.CORE_COMMAND_KEYS);
        known.addAll(Language.STEP_RULE_KEYS);
        if (mapping != null) known.addAll(mapping.commands.keySet());
        String hint = Names.didYouMean(word, known);
        if (hint != null) return hint;
        return mapping == null ? null : "Commands for this robot are defined in " + mapping.file + ".";
    }

    // ------------------------------------------------------------------ modifiers

    private void readModifiers(Step step, YNode item, Scope scope, String pass) {
        YNode id = item.get("id");
        if (id != null) {
            if (!id.isScalar() || !Names.isName(id.text)) {
                problems.error(id.line, id.describe() + " is not a valid id.", NAME_RULE);
            } else if (scope.find(id.text) != null) {
                problems.error(id.line, "the id \"" + id.text + "\" is already used on line "
                        + scope.find(id.text).line + ".", "Every step needs its own id.");
            } else {
                step.id = id.text + pass;
                step.idGiven = true;
                scope.ids.put(id.text, step);
                allIds.add(step.id);
                writtenIds.add(id.text);
            }
        }

        for (String key : Arrays.asList("start-after", "start-with", "before")) {
            YNode node = item.get(key);
            if (node == null) continue;
            if (!key.equals("before")) ownTiming.add(step);
            List<YNode> refs = node.isList() ? node.items() : Collections.singletonList(node);
            if (refs.isEmpty()) problems.error(node.line, "\"" + key + "\" needs the id of another step.");
            for (YNode ref : refs) {
                if (!ref.isScalar()) {
                    problems.error(ref.line, "\"" + key + "\" needs the id of another step, such as \""
                            + key + ": drive\".");
                    continue;
                }
                Matcher m = REF.matcher(ref.text);
                if (!m.matches()) {
                    problems.error(ref.line, "\"" + ref.text + "\" is not a step id.",
                            "Write an id, optionally with a delay: \"drive\" or \"drive + 0.5s\".");
                    continue;
                }
                double delay = 0;
                if (m.group(2) != null) {
                    String delayText = m.group(2).trim();
                    if (key.equals("before")) {
                        problems.error(ref.line, "\"before\" cannot have a delay.",
                                "Use \"start-after\" with a delay on the step \"" + m.group(1) + "\" instead.");
                        continue;
                    }
                    Double d = duration(delayText);
                    if (d == null) {
                        problems.error(ref.line, "\"" + delayText + "\" is not a length of time.", DURATION_HINT);
                        continue;
                    }
                    delay = d;
                }
                pending.add(new PendingRef(step, scope, key, m.group(1), delay, ref.line));
            }
        }

        YNode atTime = item.get("at-time");
        if (atTime != null) {
            Double seconds = durationNode(atTime, "at-time");
            if (seconds != null) {
                step.constraints.add(new Constraint.AtTime(seconds, atTime.line));
                ownTiming.add(step);
            }
        }

        YNode atLocation = item.get("at-location");
        if (atLocation != null) {
            Constraint c = location(atLocation);
            if (c != null) {
                step.constraints.add(c);
                ownTiming.add(step);
            }
        }

        YNode when = item.get("when");
        if (when != null) {
            List<YNode> conditions = when.isList() ? when.items() : Collections.singletonList(when);
            if (conditions.isEmpty()) problems.error(when.line, "\"when\" needs the name of a condition.");
            for (YNode c : conditions) {
                if (!c.isScalar()) {
                    problems.error(c.line, "\"when\" needs the name of a condition, such as \"when: shooter-ready\".");
                    continue;
                }
                String name = c.text.trim();
                boolean negate = false;
                if (name.startsWith("not ")) {
                    negate = true;
                    name = name.substring(4).trim();
                }
                if (mapping != null && !mapping.conditions.containsKey(name)) {
                    problems.error(c.line, "unknown condition \"" + name + "\".",
                            mapping.conditions.isEmpty()
                                    ? "Conditions are defined in " + mapping.file + " with <condition>."
                                    : Names.didYouMean(name, mapping.conditions.keySet()));
                    continue;
                }
                step.constraints.add(new Constraint.When(name, negate, c.line));
            }
        }

        YNode waitAtMost = item.get("wait-at-most");
        if (waitAtMost != null) {
            Double seconds = durationNode(waitAtMost, "wait-at-most");
            if (seconds != null) {
                step.waitAtMost = seconds;
                if (when == null && atLocation == null) {
                    problems.warning(waitAtMost.line, "\"wait-at-most\" has no effect here.",
                            "It limits the wait for \"when\" or \"at-location\", and this step has neither.");
                }
            }
        }
        YNode runAtMost = item.get("run-at-most");
        if (runAtMost != null) {
            Double seconds = durationNode(runAtMost, "run-at-most");
            if (seconds != null) step.runAtMost = seconds;
        }
        YNode ifLate = item.get("if-late");
        if (ifLate != null) {
            if (!ifLate.isScalar() || !(ifLate.text.equals("run") || ifLate.text.equals("skip"))) {
                problems.error(ifLate.line, "\"if-late\" must be \"skip\" or \"run\".");
            } else if (waitAtMost == null) {
                problems.error(ifLate.line, "\"if-late\" needs \"wait-at-most\" on the same step.",
                        "It says what to do when that wait runs out.");
            } else {
                step.runIfLate = ifLate.text.equals("run");
            }
        }
    }

    private Constraint location(YNode node) {
        if (!node.isMap()) {
            problems.error(node.line, "\"at-location\" needs a place.",
                    "Use {path: path-1, progress: 0.8} or {x: 72, y: 100, within: 4}.");
            return null;
        }
        if (node.has("path") || node.has("progress")) {
            if (!checkMap(node, "\"at-location\"", Language.PATH_PLACE_KEYS)) return null;
            YNode path = node.get("path");
            if (path == null || !path.isScalar()) {
                problems.error(node.line, "\"at-location\" needs \"path:\" with the name of a path.");
                return null;
            }
            if (!plan.paths.containsKey(path.text)) {
                problems.error(path.line, "there is no path called \"" + path.text + "\".",
                        Names.didYouMean(path.text, plan.paths.keySet()));
                return null;
            }
            Double progress = requiredNumber(node, "progress", "\"at-location\"");
            if (progress == null) return null;
            if (progress < 0 || progress > 1) {
                problems.error(node.keyLine("progress"),
                        "\"progress\" must be between 0 (start of the path) and 1 (end).");
                return null;
            }
            return new Constraint.AtLocation(path.text, progress, node.line);
        }
        if (!checkMap(node, "\"at-location\"", Language.FIELD_PLACE_KEYS)) return null;
        Point p;
        if (node.has("point")) {
            if (node.has("x") || node.has("y")) {
                problems.error(node.line, "\"at-location\" has both \"point\" and x/y.", "Keep only one of them.");
                return null;
            }
            YNode name = node.get("point");
            p = name.isScalar() ? plan.points.get(name.text) : null;
            if (p == null) {
                problems.error(name.line, "there is no point called " + name.describe() + " in the \"points\" section.",
                        name.isScalar() ? Names.didYouMean(name.text, plan.points.keySet()) : null);
                return null;
            }
        } else {
            Double x = requiredNumber(node, "x", "\"at-location\"");
            Double y = requiredNumber(node, "y", "\"at-location\"");
            if (x == null || y == null) return null;
            p = new Point(x, y);
        }
        double within = Language.DEFAULT_WITHIN;
        if (node.has("within")) {
            YNode w = node.get("within");
            if (!w.isNumber() || w.number() <= 0) {
                problems.error(w.line, "\"within\" must be a distance in inches greater than 0.");
                return null;
            }
            within = w.number();
        }
        return new Constraint.AtLocation(p.x, p.y, within, node.line);
    }

    // ------------------------------------------------------------------ arguments

    private void readCoreArgs(Step step, YNode value) {
        String c = "\"" + step.command + "\"";
        switch (step.kind) {
            case FOLLOW: {
                YNode name = value;
                if (value.isMap()) {
                    if (!checkMap(value, c, Language.FOLLOW_KEYS)) return;
                    name = value.get("path");
                    YNode hold = value.get("hold-end");
                    if (hold != null) {
                        if (!hold.isBoolean()) {
                            problems.error(hold.line, "\"hold-end\" must be true or false.");
                            return;
                        }
                        step.args.put("hold-end", hold.bool());
                    }
                }
                if (name == null || !name.isScalar()) {
                    problems.error(step.line, "\"follow\" needs the name of a path.", "For example: follow: path-1");
                    return;
                }
                if (!plan.paths.containsKey(name.text)) {
                    problems.error(name.line, "there is no path called \"" + name.text + "\".",
                            plan.paths.isEmpty() ? "The \"paths:\" section is empty."
                                    : Names.didYouMean(name.text, plan.paths.keySet()));
                    return;
                }
                step.args.put("path", name.text);
                if (!step.args.containsKey("hold-end")) step.args.put("hold-end", Language.DEFAULT_HOLD_END);
                followedPaths.add(name.text);
                break;
            }
            case GO_TO: {
                Point p;
                if (value.isMap() && (value.has("heading") || value.has("point"))) {
                    if (!checkMap(value, c, Language.GO_TO_KEYS)) return;
                    if (value.has("point")) {
                        if (value.has("x") || value.has("y")) {
                            problems.error(step.line, "\"go-to\" has both \"point\" and x/y.", "Keep only one of them.");
                            return;
                        }
                        p = point(value.get("point"), "\"point\"", true);
                    } else {
                        Double x = requiredNumber(value, "x", c);
                        Double y = requiredNumber(value, "y", c);
                        p = x == null || y == null ? null : new Point(x, y);
                    }
                    if (value.has("heading")) {
                        Double h = requiredNumber(value, "heading", c);
                        if (h == null) return;
                        step.args.put("heading", h);
                    }
                } else if (value.isNull()) {
                    problems.error(step.line, "\"go-to\" needs a place.",
                            "For example: go-to: {x: 56, y: 30, heading: 90}");
                    return;
                } else {
                    p = point(value, c, true);
                }
                if (p == null) return;
                step.args.put("x", p.x);
                step.args.put("y", p.y);
                break;
            }
            case TRANSLATE: {
                if (!value.isMap() || value.entries().isEmpty()) {
                    problems.error(step.line, "\"translate\" needs a distance.",
                            "Use {forward: 10, left: 0} (robot directions) or {dx: 10, dy: 0} (field directions), in inches.");
                    return;
                }
                if (!checkMap(value, c, Language.TRANSLATE_KEYS)) return;
                boolean robot = value.has("forward") || value.has("left");
                boolean field = value.has("dx") || value.has("dy");
                if (robot && field) {
                    problems.error(step.line,
                            "\"translate\" mixes robot directions (forward, left) with field directions (dx, dy).",
                            "Use one pair or the other.");
                    return;
                }
                for (String key : robot ? Arrays.asList("forward", "left") : Arrays.asList("dx", "dy")) {
                    Double d = value.has(key) ? requiredNumber(value, key, c) : Double.valueOf(0);
                    if (d == null) return;
                    step.args.put(key, d);
                }
                break;
            }
            case ROTATE: {
                YNode amount = value;
                String key = "by";
                if (value.isMap()) {
                    if (!checkMap(value, c, Language.ROTATE_KEYS)) return;
                    if (value.has("by") == value.has("to")) {
                        problems.error(step.line,
                                "\"rotate\" needs exactly one of \"by\" (a turn) or \"to\" (a heading).",
                                "For example: rotate: {to: 180}");
                        return;
                    }
                    key = value.has("by") ? "by" : "to";
                    amount = value.get(key);
                    if (value.has("tolerance")) {
                        YNode t = value.get("tolerance");
                        if (!t.isNumber() || t.number() <= 0) {
                            problems.error(t.line, "\"tolerance\" must be a number of degrees greater than 0.");
                            return;
                        }
                        step.args.put("tolerance", t.number());
                    }
                }
                if (!amount.isNumber()) {
                    problems.error(step.line, "\"rotate\" needs a number of degrees.",
                            "\"rotate: 90\" turns 90 degrees counter-clockwise; \"rotate: {to: 180}\" faces 180 degrees.");
                    return;
                }
                step.args.put(key, amount.number());
                if (!step.args.containsKey("tolerance")) {
                    step.args.put("tolerance", Language.DEFAULT_TOLERANCE);
                }
                break;
            }
            case HOLD: {
                if (value.isNull()) return;
                if (!value.isMap()) {
                    problems.error(step.line, "\"hold\" takes nothing (hold where the robot is) or a pose.",
                            "For example: hold: {x: 56, y: 30, heading: 90}");
                    return;
                }
                if (!checkMap(value, c, Language.HOLD_KEYS)) return;
                for (String key : Arrays.asList("x", "y", "heading")) {
                    Double d = requiredNumber(value, key, c);
                    if (d == null) return;
                    step.args.put(key, d);
                }
                break;
            }
            case STOP:
                if (!value.isNull()) problems.error(step.line, "\"stop\" takes no value.", "Write just \"- stop:\".");
                break;
            case WAIT: {
                Double seconds = durationNode(value, "wait");
                if (seconds != null) step.args.put("seconds", seconds);
                break;
            }
            case LOG:
                if (!value.isScalar()) {
                    problems.error(step.line, "\"log\" needs a message.", "For example: log: \"shooting now\"");
                    return;
                }
                step.args.put("text", value.text);
                break;
            default:
                throw new IllegalStateException(step.command);
        }
    }

    private void readExtensionArgs(Step step, YNode value) {
        if (mapping == null) {
            // No mapping to check against: keep the arguments as written.
            if (value.isScalar()) {
                step.args.put("value", raw(value));
            } else if (value.isMap()) {
                for (Map.Entry<String, YNode> e : value.entries().entrySet()) {
                    step.args.put(e.getKey(), raw(e.getValue()));
                }
            }
            return;
        }
        CommandDef def = mapping.commands.get(step.command);
        step.device = def.device;
        step.takesTime = def.takesTime();
        String c = "\"" + def.name + "\"";

        Map<String, YNode> given = new HashMap<>();
        if (value.isMap()) {
            List<String> names = new ArrayList<>();
            for (ParamDef p : def.params) names.add(p.name);
            for (Map.Entry<String, YNode> e : value.entries().entrySet()) {
                if (def.param(e.getKey()) == null) {
                    problems.error(value.keyLine(e.getKey()), c + " has no parameter \"" + e.getKey() + "\".",
                            names.isEmpty() ? "It takes no parameters."
                                    : firstNonNull(Names.didYouMean(e.getKey(), names),
                                    "Its parameters are: " + Names.join(names) + "."));
                    return;
                }
                given.put(e.getKey(), e.getValue());
            }
        } else if (value.isScalar()) {
            if (def.params.size() != 1) {
                problems.error(step.line,
                        def.params.isEmpty() ? c + " takes no value." : c + " has several parameters, so name them.",
                        def.params.isEmpty() ? "Write just \"- " + def.name + ":\"." : "For example: " + example(def));
                return;
            }
            given.put(def.params.get(0).name, value);
        } else if (value.isList()) {
            problems.error(step.line, c + " cannot take a list.",
                    def.params.isEmpty() ? null : "For example: " + example(def));
            return;
        }

        for (ParamDef p : def.params) {
            YNode node = given.get(p.name);
            if (node == null || node.isNull()) {
                if (p.isRequired()) {
                    problems.error(step.line, c + " needs \"" + p.name + "\".", "For example: " + example(def));
                    return;
                }
                step.args.put(p.name, p.defaultValue);
                continue;
            }
            if (!node.isScalar()) {
                problems.error(node.line, "\"" + p.name + "\" must be a single value.");
                return;
            }
            Object converted = p.values.get(node.text);
            if (converted == null) {
                boolean fits = p.type.equals("string")
                        || (p.type.equals("boolean") ? node.isBoolean() : node.isNumber());
                converted = fits ? ParamDef.convert(p.type, node.text) : null;
            }
            if (converted == null) {
                String hint = p.values.isEmpty() ? null
                        : firstNonNull(Names.didYouMean(node.text, p.values.keySet()),
                        "Known values: " + Names.join(p.values.keySet()) + ".");
                problems.error(node.line, "\"" + node.text + "\" is not a valid value for \"" + p.name + "\" ("
                        + describeType(p) + ").", hint);
                return;
            }
            String range = MappingReader.outOfRange(converted, p.min, p.max);
            if (range != null) {
                problems.error(node.line, "\"" + p.name + "\" is " + trim(((Number) converted).doubleValue())
                        + ", which is " + range + ".");
                return;
            }
            step.args.put(p.name, converted);
        }
    }

    private static Object raw(YNode v) {
        return v.isNumber() ? (Object) v.number() : v.isBoolean() ? (Object) v.bool() : v.text;
    }

    private static String describeType(ParamDef p) {
        switch (p.type) {
            case "double": return "a number";
            case "int": return "a whole number";
            case "boolean": return "true or false";
            default: return "text";
        }
    }

    private static String example(CommandDef def) {
        StringBuilder sb = new StringBuilder(def.name).append(": {");
        boolean first = true;
        for (ParamDef p : def.params) {
            if (!first) sb.append(", ");
            first = false;
            String sample = !p.values.isEmpty() ? p.values.keySet().iterator().next()
                    : p.defaultValue != null ? String.valueOf(p.defaultValue)
                    : p.type.equals("boolean") ? "true" : p.type.equals("string") ? "text"
                    : p.min != null ? trim(p.min) : "1";
            sb.append(p.name).append(": ").append(sample);
        }
        return sb.append('}').toString();
    }

    // ------------------------------------------------------------------ after reading

    /** Gives every step its position and, where the script gave none, an id. */
    private void number(Step root) {
        List<Step> order = new ArrayList<>();
        collect(root, order);
        int n = 0;
        for (Step s : order) {
            s.index = plan.steps.size();
            plan.steps.add(s);
            if (s == root) continue;
            n++;
            if (s.id == null) {
                String id = "step-" + n;
                while (allIds.contains(id)) id += "x";
                s.id = id;
                allIds.add(id);
            }
        }
    }

    private static void collect(Step step, List<Step> out) {
        out.add(step);
        for (Step child : step.children) collect(child, out);
    }

    private void resolveReferences() {
        for (PendingRef ref : pending) {
            Step target = ref.scope.find(ref.id);
            if (target == null) {
                Set<String> visible = new LinkedHashSet<>();
                for (Scope s = ref.scope; s != null; s = s.outer) visible.addAll(s.ids.keySet());
                String hint = Names.didYouMean(ref.id, visible);
                if (writtenIds.contains(ref.id)) {
                    hint = "That id is inside a \"repeat\", so it can only be used inside the same repeat.";
                } else if (hint == null) {
                    hint = "Give the other step \"id: " + ref.id + "\".";
                }
                problems.error(ref.line, "\"" + ref.key + "\" names the step \"" + ref.id
                        + "\", which does not exist.", hint);
                continue;
            }
            if (target == ref.owner) {
                problems.error(ref.line, "a step cannot wait for itself.");
                continue;
            }
            switch (ref.key) {
                case "start-after":
                    ref.owner.constraints.add(new Constraint.After(target, ref.delay, ref.line, false));
                    break;
                case "start-with":
                    ref.owner.constraints.add(new Constraint.With(target, ref.delay, ref.line, false));
                    break;
                default:   // before: the other step waits for this one
                    target.constraints.add(new Constraint.After(ref.owner, 0, ref.line, false));
            }
        }
    }

    /**
     * Adds the rules nobody writes: a step never starts before the block it is in, and inside an
     * in-order block a step without timing of its own starts when the step above it has finished.
     */
    private void addDefaultOrder(Step block) {
        Step previous = null;
        for (Step child : block.children) {
            child.constraints.add(0, new Constraint.With(block, 0, child.line, true));
            if (block.kind == Step.Kind.IN_ORDER && previous != null && !ownTiming.contains(child)) {
                child.constraints.add(1, new Constraint.After(previous, 0, child.line, true));
            }
            previous = child;
            addDefaultOrder(child);
        }
    }

    /** A step waiting for a place on a path can only start if some step follows that path. */
    private void checkLocations() {
        for (Step s : plan.steps) {
            for (Constraint c : s.constraints) {
                if (c instanceof Constraint.AtLocation && ((Constraint.AtLocation) c).path != null
                        && !followedPaths.contains(((Constraint.AtLocation) c).path)) {
                    problems.error(c.line, "\"at-location\" waits for the path \"" + ((Constraint.AtLocation) c).path
                            + "\", but no step follows that path, so this step would never start.");
                }
            }
        }
    }

    // Each step has two events: 2*index = it starts, 2*index+1 = it has finished.
    private List<List<Integer>> eventGraph() {
        List<List<Integer>> needs = new ArrayList<>();
        for (int i = 0; i < plan.steps.size() * 2; i++) needs.add(new ArrayList<Integer>());
        for (Step s : plan.steps) {
            needs.get(2 * s.index + 1).add(2 * s.index);
            for (Step child : s.children) needs.get(2 * s.index + 1).add(2 * child.index + 1);
            for (Constraint c : s.constraints) {
                if (c instanceof Constraint.After) {
                    needs.get(2 * s.index).add(2 * ((Constraint.After) c).step.index + 1);
                }
                if (c instanceof Constraint.With) {
                    needs.get(2 * s.index).add(2 * ((Constraint.With) c).step.index);
                }
            }
        }
        return needs;
    }

    /** Refuses scripts in which steps wait for each other in a circle. */
    private void checkCycles() {
        List<List<Integer>> needs = eventGraph();
        int[] state = new int[needs.size()];
        List<Integer> trail = new ArrayList<>();
        for (int e = 0; e < needs.size(); e++) {
            if (state[e] == 0 && findCycle(e, needs, state, trail)) return;
        }
    }

    private boolean findCycle(int event, List<List<Integer>> needs, int[] state, List<Integer> trail) {
        state[event] = 1;
        trail.add(event);
        for (int next : needs.get(event)) {
            if (state[next] == 1) {
                reportCycle(trail.subList(trail.indexOf(next), trail.size()));
                return true;
            }
            if (state[next] == 0 && findCycle(next, needs, state, trail)) return true;
        }
        trail.remove(trail.size() - 1);
        state[event] = 2;
        return false;
    }

    private void reportCycle(List<Integer> events) {
        List<Step> steps = new ArrayList<>();
        for (int e : events) {
            Step s = plan.steps.get(e / 2);
            if (s != plan.root && !steps.contains(s)) steps.add(s);
        }
        // Report at a rule the user actually wrote, on one of the steps in the circle.
        int line = 0;
        for (Step s : steps) {
            for (Constraint c : s.constraints) {
                Step target = c instanceof Constraint.After ? ((Constraint.After) c).step
                        : c instanceof Constraint.With ? ((Constraint.With) c).step : null;
                if (target != null && !c.implicit && steps.contains(target) && line == 0) line = c.line;
            }
        }
        if (line == 0 && !steps.isEmpty()) line = steps.get(0).line;
        StringBuilder sb = new StringBuilder();
        for (Step s : steps) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(s.label());
        }
        problems.error(line, "these steps wait for each other in a circle, so none of them could ever start: "
                + sb + ".", "Remove one of the start-after, start-with or before rules that connect them.");
    }

    /** Refuses two commands for the same device that are certain to start at the same moment. */
    private void checkSameMoment() {
        // A step "starts exactly with" another when its only rule is start-with (no delay) that step.
        // The rule "not before the block I am in" adds nothing when that other step is in the same block.
        Map<Step, Step> startsWith = new IdentityHashMap<>();
        for (Step s : plan.steps) {
            Step only = null;
            boolean exact = !s.constraints.isEmpty();
            for (Constraint c : s.constraints) {
                if (!(c instanceof Constraint.With) || ((Constraint.With) c).delay != 0) {
                    exact = false;
                    break;
                }
                Step target = ((Constraint.With) c).step;
                if (only == null || isInside(target, only)) only = target;
                else if (!isInside(only, target)) exact = false;
            }
            if (exact && only != null) startsWith.put(s, only);
        }
        Map<Step, List<Step>> groups = new IdentityHashMap<>();
        for (Step s : plan.steps) {
            if (s.device == null) continue;
            Step moment = s;
            while (startsWith.containsKey(moment)) moment = startsWith.get(moment);
            List<Step> group = groups.get(moment);
            if (group == null) groups.put(moment, group = new ArrayList<>());
            for (Step other : group) {
                if (other.device.equals(s.device)) {
                    problems.error(s.line, "\"" + s.command + "\" and \"" + other.command + "\" (line " + other.line
                            + ") would start at the same moment, and both command "
                            + (s.device.equals(Step.DRIVE) ? "the drive" : "\"" + s.device + "\"") + ".",
                            "One mechanism cannot do two things at once. Put them in order, or give one a delay.");
                    return;
                }
            }
            group.add(s);
        }
    }

    /** True when {@code step} is {@code block} or is somewhere inside it. */
    private static boolean isInside(Step step, Step block) {
        for (Step s = step; s != null; s = s.parent) if (s == block) return true;
        return false;
    }

    // ------------------------------------------------------------------ small helpers

    private static final Pattern REF = Pattern.compile("\\s*([a-z][a-z0-9_-]*)\\s*(?:\\+(.+))?");
    private static final Pattern DURATION = Pattern.compile(Language.DURATION_PATTERN);
    private static final String DURATION_HINT = "Write a time such as 2s, 0.5s or 500ms.";
    private static final String NAME_RULE =
            "Names start with a lower-case letter and use only lower-case letters, digits and dashes.";

    /** Seconds, or null when the text is not a length of time. */
    public static Double duration(String text) {
        Matcher m = DURATION.matcher(text.trim());
        if (!m.matches()) return null;
        double value = Double.parseDouble(m.group(1));
        return "ms".equals(m.group(2)) ? value / 1000.0 : value;
    }

    private Double durationNode(YNode node, String what) {
        Double seconds = node.isScalar() ? duration(node.text) : null;
        if (seconds == null) {
            problems.error(node.line, "\"" + what + "\" needs a length of time, but got " + node.describe() + ".",
                    DURATION_HINT);
        }
        return seconds;
    }

    private String text(YNode map, String key, String fallback) {
        YNode node = map.get(key);
        if (node == null || node.isNull()) return fallback;
        if (!node.isScalar()) {
            problems.error(node.line, "\"" + key + "\" must be a single line of text.");
            return fallback;
        }
        return node.text;
    }

    private Double requiredNumber(YNode map, String key, String what) {
        YNode node = map.get(key);
        if (node == null) {
            problems.error(map.line, what + " needs \"" + key + "\".");
            return null;
        }
        if (!node.isNumber()) {
            problems.error(node.line, "\"" + key + "\" must be a number, but got " + node.describe() + ".");
            return null;
        }
        return node.number();
    }

    private boolean checkMap(YNode node, String what, Set<String> allowed) {
        if (!node.isMap()) {
            StringBuilder shape = new StringBuilder("{");
            for (String key : allowed) {
                if (shape.length() > 1) shape.append(", ");
                shape.append(key).append(": ..");
            }
            problems.error(node.line, what + " must be written as " + shape + "}.");
            return false;
        }
        return checkKeys(node, what, allowed);
    }

    private boolean checkKeys(YNode node, String what, Set<String> allowed) {
        boolean ok = true;
        for (String key : node.entries().keySet()) {
            if (!allowed.contains(key)) {
                problems.error(node.keyLine(key), what + " has no \"" + key + "\".",
                        firstNonNull(Names.didYouMean(key, allowed), "Allowed here: " + Names.join(allowed) + "."));
                ok = false;
            }
        }
        return ok;
    }

    private static String firstNonNull(String a, String b) {
        return a != null ? a : b;
    }

    private static String trim(double d) {
        return d == Math.rint(d) && Math.abs(d) < 1e15 ? String.valueOf((long) d) : String.valueOf(d);
    }
}
