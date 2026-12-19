package io.github.wicrobotics.jitbrain.lang;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.wicrobotics.jitbrain.json.JsonWriter;
import io.github.wicrobotics.jitbrain.mapping.CommandDef;
import io.github.wicrobotics.jitbrain.mapping.Mapping;
import io.github.wicrobotics.jitbrain.mapping.ParamDef;

/**
 * Writes a JSON Schema for scripts, so that editors (VS Code, Android Studio, ...) can autocomplete
 * and underline mistakes while a script is typed.
 *
 * Without a mapping the schema knows the core language and accepts any other command name.
 * With a mapping it also knows the robot's own commands, their parameters and its conditions.
 * The reader stays the authority: the schema only catches what a schema can express.
 */
public final class SchemaWriter {
    private SchemaWriter() {}

    public static String write(Mapping mapping) {
        Map<String, Object> schema = map(
                "$schema", "http://json-schema.org/draft-07/schema#",
                "title", "JIT Brain script (language version " + Language.VERSION + ")",
                "description", "An autonomous routine for JIT Brain. See LANGUAGE.md.",
                "type", "object",
                "required", list("jitbrain", "start", "steps"),
                "additionalProperties", false,
                "properties", map(
                        "jitbrain", map("const", Language.VERSION,
                                "description", "The language version. Always " + Language.VERSION + "."),
                        "auto", map("type", "string",
                                "description", "The name shown on the Driver Station. Defaults to the file name."),
                        "group", map("type", "string", "description", "The group shown on the Driver Station."),
                        "then", map("type", "string",
                                "description", "The TeleOp to preselect when this autonomous ends."),
                        "start", map("$ref", "#/definitions/pose",
                                "description", "Where the robot is placed before PLAY: x and y in inches, heading in degrees."),
                        "points", map("type", "object",
                                "description", "Named field points that steps and headings can refer to.",
                                "additionalProperties", ref("point")),
                        "paths", map("type", "object",
                                "description", "Named paths. Written by the converter; safe to edit by hand.",
                                "additionalProperties", ref("path")),
                        "steps", map("$ref", "#/definitions/steps",
                                "description", "What the robot does, top to bottom.")),
                "definitions", definitions(mapping));
        return JsonWriter.write(schema);
    }

    private static Map<String, Object> definitions(Mapping mapping) {
        Map<String, Object> number = map("type", "number");
        Map<String, Object> defs = new LinkedHashMap<>();
        defs.put("point", map("description", "A field position in inches: {x: 60, y: 110} or [60, 110].",
                "oneOf", list(
                        map("type", "object", "required", list("x", "y"), "additionalProperties", false,
                                "properties", map("x", number, "y", number)),
                        map("type", "array", "items", number, "minItems", 2, "maxItems", 2))));
        defs.put("pointOrName", map("description", "A field position, or the name of an entry in \"points\".",
                "anyOf", list(ref("point"), map("type", "string"))));
        defs.put("pose", map("type", "object", "required", list("x", "y", "heading"), "additionalProperties", false,
                "properties", map("x", number, "y", number, "heading", number)));
        defs.put("duration", map("description", "A length of time: 2s, 0.5s, 500ms, or a plain number of seconds.",
                "anyOf", list(map("type", "number", "minimum", 0),
                        map("type", "string", "pattern", "^(\\d+\\.?\\d*|\\.\\d+)\\s*(ms|s)?$"))));
        Map<String, Object> stepRef = map("type", "string",
                "pattern", "^\\s*[a-z][a-z0-9_-]*\\s*(\\+\\s*(\\d+\\.?\\d*|\\.\\d+)\\s*(ms|s)?)?\\s*$",
                "description", "The id of another step, optionally with a delay: drive, or drive + 0.5s.");
        defs.put("stepRefs", map("anyOf", list(stepRef, map("type", "array", "items", stepRef, "minItems", 1))));

        Map<String, Object> simpleHeading = map("anyOf", list(
                map("enum", list("tangent", "reverse-tangent")),
                map("type", "object", "additionalProperties", false, "minProperties", 1,
                        "properties", map(
                                "constant", map("type", "number", "description", "Keep this heading, in degrees."),
                                "linear", map("type", "array", "items", number, "minItems", 2, "maxItems", 2,
                                        "description", "Turn evenly from the first heading to the second, in degrees."),
                                "facing", map("$ref", "#/definitions/pointOrName",
                                        "description", "Keep facing this field point."),
                                "tangent", map("enum", list(true, "forward", "reverse")),
                                "reverse", map("type", "boolean", "description", "Face the opposite way.")))));
        defs.put("simpleHeading", simpleHeading);
        defs.put("heading", map("description", "How the heading changes along the path. Default: tangent.",
                "anyOf", list(ref("simpleHeading"),
                        map("type", "array", "minItems", 1, "items",
                                map("type", "object", "required", list("until", "heading"), "additionalProperties", false,
                                        "properties", map(
                                                "until", map("type", "number", "exclusiveMinimum", 0, "maximum", 1,
                                                        "description", "Use this heading until this far along the path (0..1). The last piece must say 1."),
                                                "heading", ref("simpleHeading")))))));
        defs.put("path", map("type", "object", "additionalProperties", false,
                "properties", map(
                        "from", map("$ref", "#/definitions/pointOrName",
                                "description", "Where the path begins. Leave out to begin wherever the robot is."),
                        "to", map("$ref", "#/definitions/pointOrName", "description", "Where the path ends."),
                        "curve", map("type", "array", "items", ref("pointOrName"),
                                "description", "Bezier control points between start and end. Leave out for a straight line."),
                        "through", map("type", "array", "items", ref("pointOrName"),
                                "description", "Points the path must pass through, instead of control points."),
                        "heading", ref("heading"),
                        "segments", map("type", "array", "minItems", 1, "items", ref("path"),
                                "description", "Several lines or curves driven as one path."))));

        defs.put("steps", map("type", "array", "items", ref("step")));
        defs.put("step", step(mapping));
        return defs;
    }

    private static Map<String, Object> step(Mapping mapping) {
        Map<String, Object> number = map("type", "number");
        Map<String, Object> props = new LinkedHashMap<>();

        // ---- core commands ----
        props.put("follow", map("description", "Drive a path from the \"paths\" section. Finishes when the path does.",
                "anyOf", list(map("type", "string"),
                        map("type", "object", "required", list("path"), "additionalProperties", false,
                                "properties", map("path", map("type", "string"),
                                        "hold-end", map("type", "boolean",
                                                "description", "Keep holding the end position afterwards. Default true."))))));
        props.put("go-to", map("description", "Drive in a straight line from where the robot is to a place.",
                "anyOf", list(ref("pointOrName"),
                        map("type", "object", "additionalProperties", false,
                                "properties", map("x", number, "y", number, "point", map("type", "string"),
                                        "heading", map("type", "number",
                                                "description", "Heading to arrive with, in degrees. Leave out to keep the current one."))))));
        props.put("translate", map("description", "Move a distance without turning, in inches.",
                "type", "object", "additionalProperties", false, "minProperties", 1,
                "properties", map("forward", number, "left", number, "dx", number, "dy", number)));
        props.put("rotate", map("description", "Turn on the spot. A number turns by that many degrees (counter-clockwise is positive).",
                "anyOf", list(number,
                        map("type", "object", "additionalProperties", false,
                                "properties", map("by", number, "to", number,
                                        "tolerance", map("type", "number", "exclusiveMinimum", 0))))));
        props.put("hold", map("description", "Hold a position against pushes. Empty: hold where the robot is now.",
                "anyOf", list(map("type", "null"), ref("pose"))));
        props.put("stop", map("description", "Let go of the drive motors.", "type", "null"));
        props.put("wait", map("$ref", "#/definitions/duration", "description", "Do nothing for this long."));
        props.put("log", map("type", "string", "description", "Show a message on the Driver Station."));
        props.put("together", map("$ref", "#/definitions/steps",
                "description", "Start all of these steps at the same moment. Finishes when the last one does."));
        props.put("in-order", map("$ref", "#/definitions/steps",
                "description", "Run these steps one after another. Useful inside \"together\"."));
        props.put("repeat", map("description", "Run a list of steps several times.",
                "type", "object", "required", list("times", "steps"), "additionalProperties", false,
                "properties", map("times", map("type", "integer", "minimum", 1, "maximum", 100),
                        "steps", ref("steps"))));

        // ---- the robot's own commands ----
        List<Object> commandNames = new ArrayList<>();
        commandNames.addAll(Language.CORE_COMMAND_KEYS);
        if (mapping != null) {
            for (CommandDef def : mapping.commands.values()) {
                props.put(def.name, command(def));
                commandNames.add(def.name);
            }
        }

        // ---- modifiers ----
        props.put("id", map("type", "string", "pattern", "^[a-z][a-z0-9_-]*$",
                "description", "A name for this step, so other steps can refer to it."));
        props.put("start-after", map("$ref", "#/definitions/stepRefs",
                "description", "Start once the named step (or every step in the list) has finished."));
        props.put("start-with", map("$ref", "#/definitions/stepRefs",
                "description", "Start once the named step has started."));
        props.put("before", map("$ref", "#/definitions/stepRefs",
                "description", "The named step waits until this one has finished."));
        props.put("at-time", map("$ref", "#/definitions/duration",
                "description", "Not earlier than this long after PLAY."));
        props.put("at-location", map("description", "Start when the robot gets to a place.",
                "anyOf", list(
                        map("type", "object", "required", list("path", "progress"), "additionalProperties", false,
                                "properties", map("path", map("type", "string"),
                                        "progress", map("type", "number", "minimum", 0, "maximum", 1))),
                        map("type", "object", "additionalProperties", false,
                                "properties", map("x", number, "y", number, "point", map("type", "string"),
                                        "within", map("type", "number", "exclusiveMinimum", 0,
                                                "description", "How close counts, in inches. Default "
                                                        + (int) Language.DEFAULT_WITHIN + "."))))));
        Map<String, Object> condition = map("type", "string");
        if (mapping != null && !mapping.conditions.isEmpty()) {
            List<Object> names = new ArrayList<>();
            for (String name : mapping.conditions.keySet()) {
                names.add(name);
                names.add("not " + name);
            }
            condition = map("enum", names);
        }
        props.put("when", map("description", "Start only once this condition is true. \"not name\" waits for it to be false.",
                "anyOf", list(condition, map("type", "array", "items", condition, "minItems", 1))));
        props.put("wait-at-most", map("$ref", "#/definitions/duration",
                "description", "The longest to wait for \"when\" or \"at-location\". Then the step is skipped (see if-late)."));
        props.put("run-at-most", map("$ref", "#/definitions/duration",
                "description", "The longest the step may run. Then it is stopped and the script moves on."));
        props.put("if-late", map("enum", list("skip", "run"),
                "description", "What to do when wait-at-most runs out: skip the step (default) or run it anyway."));

        Map<String, Object> object = map("type", "object", "properties", props, "minProperties", 1);
        if (mapping != null) {
            // With the robot's commands known, anything else is a typo, and a step has exactly one command.
            object.put("additionalProperties", false);
            List<Object> one = new ArrayList<>();
            for (Object name : commandNames) one.add(map("required", list(name)));
            object.put("oneOf", one);
        }
        List<Object> bare = new ArrayList<>(Arrays.<Object>asList("stop", "hold"));
        if (mapping != null) {
            for (CommandDef def : mapping.commands.values()) {
                boolean needsValue = false;
                for (ParamDef p : def.params) needsValue |= p.isRequired();
                if (!needsValue) bare.add(def.name);
            }
        }
        Map<String, Object> bareWord = mapping != null ? map("enum", bare) : map("type", "string");
        return map("description", "One step: a command, plus optional rules about when it starts.",
                "anyOf", list(object, bareWord));
    }

    private static Map<String, Object> command(CommandDef def) {
        String about = "Robot command (" + def.device + "." + def.method + ").";
        if (def.params.isEmpty()) return map("description", about, "type", "null");
        Map<String, Object> props = new LinkedHashMap<>();
        List<Object> required = new ArrayList<>();
        for (ParamDef p : def.params) {
            props.put(p.name, param(p));
            if (p.isRequired()) required.add(p.name);
        }
        Map<String, Object> named = map("type", "object", "additionalProperties", false, "properties", props);
        if (!required.isEmpty()) named.put("required", required);
        List<Object> forms = new ArrayList<>();
        forms.add(named);
        if (def.params.size() == 1) forms.add(param(def.params.get(0)));
        if (required.isEmpty()) forms.add(map("type", "null"));
        return map("description", about, "anyOf", forms);
    }

    private static Map<String, Object> param(ParamDef p) {
        Map<String, Object> typed = new LinkedHashMap<>();
        switch (p.type) {
            case "double": typed.put("type", "number"); break;
            case "int": typed.put("type", "integer"); break;
            case "boolean": typed.put("type", "boolean"); break;
            default: typed.put("type", "string");
        }
        if (p.min != null) typed.put("minimum", p.min);
        if (p.max != null) typed.put("maximum", p.max);
        if (p.values.isEmpty()) return typed;
        if (p.type.equals("string")) return map("enum", new ArrayList<Object>(p.values.keySet()));
        return map("anyOf", list(map("enum", new ArrayList<Object>(p.values.keySet())), typed));
    }

    private static Map<String, Object> ref(String name) {
        return map("$ref", "#/definitions/" + name);
    }

    private static Map<String, Object> map(Object... keysAndValues) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) m.put((String) keysAndValues[i], keysAndValues[i + 1]);
        return m;
    }

    private static List<Object> list(Object... items) {
        return new ArrayList<>(Arrays.asList(items));
    }
}
