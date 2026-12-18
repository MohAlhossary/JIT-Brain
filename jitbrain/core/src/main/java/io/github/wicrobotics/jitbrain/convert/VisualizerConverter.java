package io.github.wicrobotics.jitbrain.convert;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.wicrobotics.jitbrain.geometry.Point;
import io.github.wicrobotics.jitbrain.geometry.PathGeometry;
import io.github.wicrobotics.jitbrain.json.Json;
import io.github.wicrobotics.jitbrain.lang.Language;
import io.github.wicrobotics.jitbrain.plan.HeadingSpec;
import io.github.wicrobotics.jitbrain.plan.PathSpec;
import io.github.wicrobotics.jitbrain.util.Names;

/**
 * Turns a Pedro Pathing Visualizer project (the {@code .pp} / {@code .pp.json} file it saves) into a
 * JIT Brain script.
 *
 * {@link #convert} writes a new script: {@code start}, {@code paths} and a first {@code steps} list
 * that drives the paths in the Visualizer's order. {@link #merge} updates an existing script from a
 * changed drawing: it replaces {@code start} and {@code paths} and leaves every other line, including
 * comments, exactly as it was.
 *
 * Reads Visualizer project format 2.x.
 */
public final class VisualizerConverter {
    private VisualizerConverter() {}

    /** A converted script, plus anything the person converting should know about. */
    public static final class Result {
        /** The complete script text. */
        public final String yaml;
        /** Things that could not be carried over exactly, in plain words. Often empty. */
        public final List<String> notes;
        /** For {@link #merge}: false when the drawing has not changed, so the script is untouched. */
        public final boolean changed;

        Result(String yaml, List<String> notes, boolean changed) {
            this.yaml = yaml;
            this.notes = Collections.unmodifiableList(notes);
            this.changed = changed;
        }
    }

    /**
     * @param json       the text of the Visualizer file
     * @param sourceName the Visualizer file's name, for the comment in the script (may be null)
     * @param autoName   the name to show on the Driver Station (null: taken from {@code sourceName})
     * @throws IllegalArgumentException when the text is not a Visualizer project
     */
    public static Result convert(String json, String sourceName, String autoName) {
        Drawing drawing = new Drawing(json);
        if (autoName == null) autoName = nameFrom(sourceName);
        StringBuilder sb = new StringBuilder();
        sb.append("# A JIT Brain autonomous. The language is described in LANGUAGE.md.\n");
        sb.append("jitbrain: ").append(Language.VERSION).append('\n');
        sb.append("auto: ").append(quoteIfNeeded(autoName)).append('\n');
        sb.append(drawing.startSection());
        sb.append('\n');
        sb.append(pathsComment(sourceName, drawing));
        sb.append(drawing.pathsSection());
        sb.append('\n');
        sb.append("# ---- steps: yours to edit. Converting the drawing again never changes them. ----\n");
        sb.append(drawing.stepsSection());
        return new Result(sb.toString(), drawing.notes, true);
    }

    /**
     * Updates {@code start} and {@code paths} in an existing script from a changed drawing.
     * Steps that follow a path the drawing no longer has are left alone; the reader will point them out.
     */
    public static Result merge(String existingYaml, String json, String sourceName) {
        Drawing drawing = new Drawing(json);
        Matcher stamp = STAMP.matcher(existingYaml);
        if (stamp.find() && stamp.group(1).equals(drawing.id())) {
            return new Result(existingYaml, drawing.notes, false);
        }

        String newline = existingYaml.contains("\r\n") ? "\r\n" : "\n";
        List<String> lines = new ArrayList<>();
        Collections.addAll(lines, existingYaml.split("\r?\n", -1));
        if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) lines.remove(lines.size() - 1);

        // Drop the old "paths" comment; a fresh one is written with the new section.
        for (int i = lines.size() - 1; i >= 0; i--) {
            if (lines.get(i).startsWith(PATHS_COMMENT_PREFIX)) lines.remove(i);
        }

        List<String> pathsBlock = split(pathsComment(sourceName, drawing) + drawing.pathsSection());
        List<String> startBlock = split(drawing.startSection());

        int[] paths = section(lines, "paths");
        if (paths != null) {
            replace(lines, paths, pathsBlock);
        } else {
            int[] steps = section(lines, "steps");
            int at = steps != null ? leadingComments(lines, steps[0]) : lines.size();
            pathsBlock.add("");
            lines.addAll(at, pathsBlock);
        }
        int[] start = section(lines, "start");
        if (start != null) {
            replace(lines, start, startBlock);
        } else {
            int[] first = section(lines, "paths");
            lines.addAll(leadingComments(lines, first[0]), startBlock);
        }

        StringBuilder sb = new StringBuilder();
        for (String line : lines) sb.append(line).append(newline);
        return new Result(sb.toString(), drawing.notes, true);
    }

    /** A short fingerprint of a drawing's start and paths, as stored in a script's paths comment. */
    public static String drawingId(String json) {
        return new Drawing(json).id();
    }

    // ------------------------------------------------------------------ script text helpers

    private static final String PATHS_COMMENT_PREFIX = "# ---- paths:";
    private static final Pattern STAMP = Pattern.compile("\\[drawing ([0-9a-f]{8})\\]");
    private static final Pattern TOP_KEY = Pattern.compile("^([a-z][a-z0-9-]*):.*");

    private static String pathsComment(String sourceName, Drawing drawing) {
        return PATHS_COMMENT_PREFIX + " written by the converter"
                + (sourceName == null ? "" : " from " + sourceName)
                + " [drawing " + drawing.id() + "]. Converting again replaces \"start\" and \"paths\" only. ----\n";
    }

    private static List<String> split(String block) {
        List<String> out = new ArrayList<>();
        Collections.addAll(out, block.split("\n"));
        return out;
    }

    /** {first line, line after the last} of a top-level section, or null when the script has none. */
    private static int[] section(List<String> lines, String key) {
        for (int i = 0; i < lines.size(); i++) {
            Matcher m = TOP_KEY.matcher(lines.get(i));
            if (!m.matches() || !m.group(1).equals(key)) continue;
            int end = i + 1;
            int lastContent = i;
            while (end < lines.size() && !TOP_KEY.matcher(lines.get(end)).matches()) {
                String line = lines.get(end);
                // Indented lines belong to the section. Blank lines and unindented comments after its
                // last indented line belong to whatever comes next.
                if (!line.trim().isEmpty() && (line.startsWith(" ") || line.startsWith("\t"))) lastContent = end;
                end++;
            }
            return new int[]{i, lastContent + 1};
        }
        return null;
    }

    /** Moves an insertion point above the comment lines that sit directly on top of a section. */
    private static int leadingComments(List<String> lines, int at) {
        while (at > 0 && lines.get(at - 1).startsWith("#")) at--;
        return at;
    }

    private static void replace(List<String> lines, int[] range, List<String> with) {
        for (int i = range[1] - 1; i >= range[0]; i--) lines.remove(i);
        lines.addAll(range[0], with);
    }

    private static String nameFrom(String sourceName) {
        if (sourceName == null) return "Autonomous";
        String name = sourceName.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        for (String ending : new String[]{".pp.json", ".json", ".pp"}) {
            if (name.toLowerCase().endsWith(ending)) {
                name = name.substring(0, name.length() - ending.length());
                break;
            }
        }
        return name.isEmpty() ? "Autonomous" : name;
    }

    static String quoteIfNeeded(String text) {
        boolean plain = !text.isEmpty() && text.equals(text.trim())
                && Character.isLetterOrDigit(text.charAt(0))
                && !text.contains(": ") && !text.contains(" #") && !text.endsWith(":")
                && !text.equals("true") && !text.equals("false") && !text.equals("null")
                && !text.matches("[-+]?[0-9.]+([eE][-+]?[0-9]+)?");
        if (plain) return text;
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** Numbers as the Visualizer's own code export writes them: four decimals, no trailing zeros. */
    static String num(double d) {
        double rounded = Math.rint(d * 10000.0) / 10000.0;
        if (rounded == Math.rint(rounded)) return String.valueOf((long) rounded);
        String s = String.format(java.util.Locale.ROOT, "%.4f", rounded);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static String point(Point p) {
        return "{x: " + num(p.x) + ", y: " + num(p.y) + "}";
    }

    // ------------------------------------------------------------------ the drawing

    /** One Visualizer project, read into paths and a first list of steps. */
    private static final class Drawing {
        final List<String> notes = new ArrayList<>();
        private final double startX;
        private final double startY;
        private double startHeading;
        private final List<PathSpec> paths = new ArrayList<>();
        /** Visualizer line id to the name of the script path that drives it. */
        private final Map<String, String> pathOfLine = new HashMap<>();
        private final Map<String, double[]> waitsOfPath = new LinkedHashMap<>();
        private final List<Object> sequence;
        private final Set<String> usedNames = new HashSet<>();
        private boolean firstSegment = true;
        private Point cursor;

        @SuppressWarnings("unchecked")
        Drawing(String json) {
            Object parsed;
            try {
                parsed = Json.parse(json);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("this is not a Pedro Pathing Visualizer file: " + e.getMessage());
            }
            if (!(parsed instanceof Map)) throw notAProject("it does not start with {");
            Map<String, Object> root = (Map<String, Object>) parsed;
            Map<String, Object> start = object(root.get("startPoint"));
            if (start == null || !(root.get("lines") instanceof List)) {
                throw notAProject("it has no \"startPoint\" or no \"lines\"");
            }
            Object version = root.get("version");
            if (version instanceof String && !((String) version).startsWith("2.")) {
                notes.add("This file is Visualizer format " + version + "; the converter was written for 2.x. "
                        + "Check the paths, or open and save the file in the current Visualizer first.");
            }
            startX = number(start, "x", 0);
            startY = number(start, "y", 0);
            startHeading = number(start, "headingDeg", 0);
            cursor = new Point(startX, startY);

            int n = 0;
            for (Object item : (List<Object>) root.get("lines")) {
                Map<String, Object> line = object(item);
                if (line == null) continue;
                n++;
                String name = uniqueName(line.get("name") instanceof String ? (String) line.get("name") : "", "path-" + n);
                Point from = cursor;
                PathSpec path = path(name, line, name);
                if (path == null) continue;
                paths.add(path.startingAt(from));
                waitsOfPath.put(name, new double[]{wait(line, "Before"), wait(line, "After")});
            }
            sequence = root.get("sequence") instanceof List ? (List<Object>) root.get("sequence") : new ArrayList<>();
        }

        private static IllegalArgumentException notAProject(String why) {
            return new IllegalArgumentException("this is not a Pedro Pathing Visualizer file: " + why + ".");
        }

        private String uniqueName(String wanted, String fallback) {
            String base = Names.slug(wanted, fallback);
            if (!Names.isName(base)) base = "path-" + base;
            String name = base;
            for (int k = 2; usedNames.contains(name) || Language.isReserved(name); k++) name = base + "-" + k;
            usedNames.add(name);
            return name;
        }

        @SuppressWarnings("unchecked")
        private PathSpec path(String name, Map<String, Object> line, String topName) {
            if (line.get("id") instanceof String) pathOfLine.put((String) line.get("id"), topName);
            if ("compound".equals(line.get("kind"))) {
                Point from = cursor;
                List<PathSpec> parts = new ArrayList<>();
                Object segments = line.get("segments");
                if (segments instanceof List) {
                    for (Object item : (List<Object>) segments) {
                        Map<String, Object> child = object(item);
                        PathSpec part = child == null ? null : path(null, child, topName);
                        if (part != null) parts.add(part);
                    }
                }
                if (parts.isEmpty()) {
                    notes.add("The group \"" + topName + "\" has no segments and was left out.");
                    return null;
                }
                HeadingSpec heading = null;
                Map<String, Object> h = object(line.get("heading"));
                if (h != null) {
                    PathSpec shape = new PathSpec(null, 0, from, cursor, null, null, null, parts);
                    heading = heading(h, shape, from, topName);
                }
                return new PathSpec(name, 0, null, cursor, null, null, heading, parts);
            }

            Map<String, Object> end = object(line.get("endPoint"));
            if (end == null) {
                notes.add("A line in \"" + topName + "\" has no end point and was left out.");
                return null;
            }
            Point from = cursor;
            Point to = new Point(number(end, "x", 0), number(end, "y", 0));
            List<Point> curve = points(line.get("controlPoints"));
            List<Point> through = points(line.get("throughPoints"));
            if (!through.isEmpty()) curve = new ArrayList<>();   // the Visualizer never exports both
            Map<String, Object> h = object(line.get("heading"));
            PathSpec shape = new PathSpec(null, 0, from, to, curve, through, HeadingSpec.tangent(false), null);
            HeadingSpec heading = h == null ? HeadingSpec.tangent(false) : heading(h, shape, from, topName);

            // Like the Visualizer's own code export: a first line with a linear heading sets the start heading.
            if (firstSegment && heading.kind == HeadingSpec.Kind.LINEAR) startHeading = heading.from;
            firstSegment = false;
            cursor = to;
            return new PathSpec(name, 0, null, to, curve, through, heading, null);
        }

        private HeadingSpec heading(Map<String, Object> h, PathSpec shape, Point from, String pathName) {
            Object type = h.get("type");
            if ("linear".equals(type)) {
                return HeadingSpec.linear(number(h, "startDeg", 0), number(h, "endDeg", 0), false);
            }
            if ("constant".equals(type)) return HeadingSpec.constant(number(h, "degrees", 0));
            if ("tangential".equals(type)) return HeadingSpec.tangent(Boolean.TRUE.equals(h.get("reverse")));
            if ("piecewise".equals(type)) return piecewise(h, shape, from, pathName);
            notes.add("\"" + pathName + "\": unknown heading type \"" + type + "\"; \"tangent\" was used.");
            return HeadingSpec.tangent(false);
        }

        @SuppressWarnings("unchecked")
        private HeadingSpec piecewise(Map<String, Object> h, PathSpec shape, Point from, String pathName) {
            Map<String, Object> holder = object(h.get("piecewiseHeading"));
            List<Map<String, Object>> segments = new ArrayList<>();
            if (holder != null && holder.get("segments") instanceof List) {
                for (Object item : (List<Object>) holder.get("segments")) {
                    Map<String, Object> s = object(item);
                    if (s != null) segments.add(s);
                }
            }
            Collections.sort(segments, new Comparator<Map<String, Object>>() {
                @Override
                public int compare(Map<String, Object> a, Map<String, Object> b) {
                    return Double.compare(number(a, "startProgress", 0), number(b, "startProgress", 0));
                }
            });

            PathGeometry geometry = PathGeometry.of(shape, from);
            List<HeadingSpec.Piece> pieces = new ArrayList<>();
            double previous = 0;
            // The angle each piece ends on, for pieces that continue from the one before.
            Double previousEnd = null;
            for (int i = 0; i < segments.size(); i++) {
                Map<String, Object> s = segments.get(i);
                double until = Math.max(0, Math.min(1, number(s, "endProgress", 1)));
                Map<String, Object> params = object(s.get("parameters"));
                if (params == null) params = new HashMap<>();
                Object kind = s.get("interpolationType");
                boolean reversed = Boolean.TRUE.equals(s.get("reversed"));
                boolean linked = Boolean.TRUE.equals(s.get("continueFromPrevious")) && i > 0 && previousEnd != null;

                HeadingSpec piece;
                Double end;
                if ("tangential".equals(kind)) {
                    piece = HeadingSpec.tangent(reversed);
                    end = geometry.tangentAt(until) + (reversed ? 180 : 0);
                } else if ("constant".equals(kind)) {
                    double degrees = linked ? previousEnd : number(params, "degrees", 0);
                    piece = HeadingSpec.constant(degrees);
                    end = degrees;
                } else if ("linear".equals(kind)) {
                    double startDeg = linked ? previousEnd : number(params, "startDeg", 0);
                    piece = HeadingSpec.linear(startDeg, number(params, "endDeg", 0), reversed);
                    end = number(params, "endDeg", 0);
                } else if ("facing-point".equals(kind)) {
                    Map<String, Object> target = object(params.get("point"));
                    if (target == null) {
                        notes.add("\"" + pathName + "\": heading piece " + (i + 1) + " faces a point but has none; it was left out.");
                        continue;
                    }
                    Point p = new Point(number(target, "x", 0), number(target, "y", 0));
                    piece = HeadingSpec.facing(p, reversed);
                    Point at = geometry.pointAt(until);
                    end = Math.toDegrees(Math.atan2(p.y - at.y, p.x - at.x)) + (reversed ? 180 : 0);
                } else {
                    notes.add("\"" + pathName + "\": heading piece " + (i + 1) + " has an unknown type and was left out.");
                    continue;
                }
                if (until <= previous) {
                    notes.add("\"" + pathName + "\": heading piece " + (i + 1) + " does not move forward along the path and was left out.");
                    continue;
                }
                if (linked && geometry.isApproximate()) {
                    notes.add("\"" + pathName + "\": heading piece " + (i + 1) + " continues from the piece before it on a "
                            + "curve through points; its start angle is close but may not be exact.");
                }
                pieces.add(new HeadingSpec.Piece(until, piece));
                previous = until;
                previousEnd = end;
            }
            if (pieces.isEmpty()) {
                notes.add("\"" + pathName + "\": its piecewise heading had no usable pieces; \"tangent\" was used.");
                return HeadingSpec.tangent(false);
            }
            HeadingSpec.Piece last = pieces.get(pieces.size() - 1);
            if (last.until < 1) {
                notes.add("\"" + pathName + "\": the last heading piece was extended to the end of the path.");
                pieces.set(pieces.size() - 1, new HeadingSpec.Piece(1, last.heading));
            }
            return pieces.size() == 1 ? pieces.get(0).heading : HeadingSpec.piecewise(pieces);
        }

        private static double wait(Map<String, Object> line, String which) {
            double ms = number(line, "wait" + which + "Ms", -1);
            if (ms < 0) {
                Map<String, Object> w = object(line.get("wait" + which));
                ms = w == null ? 0 : number(w, "durationMs", 0);
            }
            return Math.max(0, ms);
        }

        // ---- writing ----

        String startSection() {
            return "start: {x: " + num(startX) + ", y: " + num(startY) + ", heading: " + num(startHeading) + "}\n";
        }

        String pathsSection() {
            if (paths.isEmpty()) return "paths: {}\n";
            StringBuilder sb = new StringBuilder("paths:\n");
            for (PathSpec path : paths) {
                sb.append("  ").append(path.name).append(":\n");
                writePath(path, "    ", "    ", sb);
            }
            return sb.toString();
        }

        /** @param first indent of the first line (a list item supplies its own dash) */
        private void writePath(PathSpec path, String first, String indent, StringBuilder sb) {
            String lead = first;
            if (path.from != null) {
                sb.append(lead).append("from: ").append(point(path.from)).append('\n');
                lead = indent;
            }
            if (path.isCompound()) {
                if (path.heading != null) {
                    sb.append(lead).append("heading: ");
                    writeHeading(path.heading, indent, sb);
                    lead = indent;
                }
                sb.append(lead).append("segments:\n");
                for (PathSpec segment : path.segments) {
                    writePath(segment, indent + "  - ", indent + "    ", sb);
                }
                return;
            }
            sb.append(lead).append("to: ").append(point(path.to)).append('\n');
            writePoints("curve", path.curve, indent, sb);
            writePoints("through", path.through, indent, sb);
            sb.append(indent).append("heading: ");
            writeHeading(path.heading, indent, sb);
        }

        private static void writePoints(String key, List<Point> points, String indent, StringBuilder sb) {
            if (points.isEmpty()) return;
            sb.append(indent).append(key).append(": [");
            for (int i = 0; i < points.size(); i++) {
                if (i > 0) sb.append(", ");
                sb.append('[').append(num(points.get(i).x)).append(", ").append(num(points.get(i).y)).append(']');
            }
            sb.append("]\n");
        }

        private static void writeHeading(HeadingSpec h, String indent, StringBuilder sb) {
            if (h.kind != HeadingSpec.Kind.PIECEWISE) {
                sb.append(simpleHeading(h)).append('\n');
                return;
            }
            sb.setLength(sb.length() - 1);   // no space after "heading:"
            sb.append('\n');
            for (HeadingSpec.Piece piece : h.pieces) {
                sb.append(indent).append("  - {until: ").append(num(piece.until)).append(", heading: ")
                        .append(simpleHeading(piece.heading)).append("}\n");
            }
        }

        private static String simpleHeading(HeadingSpec h) {
            String reverse = h.reverse ? ", reverse: true" : "";
            switch (h.kind) {
                case CONSTANT: return "{constant: " + num(h.from) + "}";
                case LINEAR: return "{linear: [" + num(h.from) + ", " + num(h.to) + "]" + reverse + "}";
                case FACING: return "{facing: " + point(h.target) + reverse + "}";
                default: return h.reverse ? "reverse-tangent" : "tangent";
            }
        }

        String stepsSection() {
            StringBuilder sb = new StringBuilder("steps:\n");
            List<String> order = new ArrayList<>();   // path names, or "wait <ms> <name>"
            for (Object item : sequence) {
                Map<String, Object> entry = object(item);
                if (entry == null) continue;
                if ("wait".equals(entry.get("kind"))) {
                    double ms = number(entry, "durationMs", 0);
                    Object name = entry.get("name");
                    if (ms > 0) order.add("wait " + ms + " " + (name instanceof String ? name : ""));
                } else {
                    String path = pathOfLine.get(String.valueOf(entry.get("lineId")));
                    // The lines of one group arrive one by one, but the group is a single path.
                    if (path != null && (order.isEmpty() || !order.get(order.size() - 1).equals(path))) order.add(path);
                }
            }
            boolean anyPath = false;
            for (String entry : order) anyPath |= !entry.startsWith("wait ");
            if (!anyPath) {
                order.clear();
                for (PathSpec path : paths) order.add(path.name);
            }
            if (order.isEmpty()) return "steps: []\n";
            for (String entry : order) {
                if (entry.startsWith("wait ")) {
                    String[] parts = entry.split(" ", 3);
                    writeWait(Double.parseDouble(parts[1]), parts.length > 2 ? parts[2] : "", sb);
                    continue;
                }
                double[] waits = waitsOfPath.get(entry);
                if (waits != null && waits[0] > 0) writeWait(waits[0], "", sb);
                sb.append("  - follow: ").append(entry).append('\n');
                if (waits != null && waits[1] > 0) writeWait(waits[1], "", sb);
            }
            return sb.toString();
        }

        private static void writeWait(double ms, String name, StringBuilder sb) {
            sb.append("  - wait: ");
            if (ms % 1000 == 0 || ms >= 100) sb.append(num(ms / 1000.0)).append('s');
            else sb.append(num(ms)).append("ms");
            if (!name.trim().isEmpty()) sb.append("    # ").append(name.trim().replace('\n', ' '));
            sb.append('\n');
        }

        /** Changes when, and only when, the converted start or paths change. */
        String id() {
            try {
                byte[] hash = MessageDigest.getInstance("SHA-1")
                        .digest((startSection() + pathsSection()).getBytes(StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < 4; i++) sb.append(String.format("%02x", hash[i] & 0xff));
                return sb.toString();
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }

        // ---- JSON helpers ----

        @SuppressWarnings("unchecked")
        private static Map<String, Object> object(Object o) {
            return o instanceof Map ? (Map<String, Object>) o : null;
        }

        private static double number(Map<String, Object> map, String key, double fallback) {
            Object v = map.get(key);
            return v instanceof Number ? ((Number) v).doubleValue() : fallback;
        }

        @SuppressWarnings("unchecked")
        private static List<Point> points(Object o) {
            List<Point> out = new ArrayList<>();
            if (o instanceof List) {
                for (Object item : (List<Object>) o) {
                    Map<String, Object> p = object(item);
                    if (p != null) out.add(new Point(number(p, "x", 0), number(p, "y", 0)));
                }
            }
            return out;
        }
    }
}
