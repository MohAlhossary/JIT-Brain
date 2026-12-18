package io.github.wicrobotics.jitbrain.yaml;

import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.api.lowlevel.Compose;
import org.snakeyaml.engine.v2.exceptions.Mark;
import org.snakeyaml.engine.v2.exceptions.MarkedYamlEngineException;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.NodeTuple;
import org.snakeyaml.engine.v2.nodes.ScalarNode;
import org.snakeyaml.engine.v2.nodes.SequenceNode;
import org.snakeyaml.engine.v2.nodes.Tag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.wicrobotics.jitbrain.util.ScriptError;

/**
 * Reads the strict subset of YAML that JIT Brain scripts use.
 *
 * Allowed: mappings, lists, quoted and unquoted values, comments, and the inline forms
 * {@code {a: 1}} and {@code [1, 2]}. Refused, each with a clear message: tabs for indentation,
 * anchors and aliases ({@code &x}, {@code *x}), custom tags ({@code !x}), several documents in
 * one file ({@code ---}), mappings used as keys, and the same key written twice.
 */
public final class YamlParser {
    private YamlParser() {}

    public static YNode parse(String text, String file) {
        // A UTF-8 byte order mark (Windows Notepad adds one) is not part of the script.
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        refuseTabs(text, file);
        Optional<Node> root;
        try {
            LoadSettings settings = LoadSettings.builder().setLabel(file).setUseMarks(true).build();
            root = new Compose(settings).composeString(text);
        } catch (MarkedYamlEngineException e) {
            Optional<Mark> mark = e.getProblemMark();
            int line = mark.isPresent() ? mark.get().getLine() + 1 : 0;
            String bare = bareCommandAbove(text, line);
            if (bare != null) {
                // "- stop" is fine alone, but with options below it the command needs its colon.
                throw new ScriptError(file, line - 1, "\"" + bare + "\" has options below it, so it needs a colon.",
                        "Write \"- " + bare + ":\".");
            }
            throw new ScriptError(file, line, "this is not valid YAML: " + e.getProblem() + ".",
                    hintFor(e.getProblem()));
        } catch (YamlEngineException e) {
            throw new ScriptError(file, 0, "this is not valid YAML: " + e.getMessage() + ".", null);
        }
        if (!root.isPresent()) return YNode.nothing(1);
        return convert(root.get(), file);
    }

    /** The command on the line above the given one, when that line is just a dash and one word. */
    private static String bareCommandAbove(String text, int line) {
        String[] lines = text.split("\n", -1);
        if (line < 2 || line > lines.length) return null;
        String above = lines[line - 2];
        int hash = above.indexOf(" #");
        if (hash >= 0) above = above.substring(0, hash);
        above = above.trim();
        if (!above.startsWith("- ")) return null;
        String word = above.substring(2).trim();
        if (word.isEmpty() || !lines[line - 1].contains(":")) return null;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (!(c == '-' || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9'))) return null;
        }
        return word;
    }

    private static void refuseTabs(String text, String file) {
        int line = 1;
        boolean indent = true;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                line++;
                indent = true;
            } else if (indent) {
                if (c == '\t') {
                    throw new ScriptError(file, line, "this line is indented with a tab.",
                            "Use spaces: two spaces for each level.");
                }
                if (c != ' ') indent = false;
            }
        }
    }

    private static String hintFor(String problem) {
        if (problem == null) return null;
        if (problem.contains("mapping values are not allowed")) {
            return "Check the indentation, and that every \"key: value\" has a space after the colon.";
        }
        if (problem.contains("could not find expected ':'")) {
            return "A key is missing its colon, or a line is indented differently from the lines around it.";
        }
        if (problem.contains("expected <block end>")) {
            return "A line is indented differently from the lines around it.";
        }
        if (problem.contains("found character")) {
            return "If this text is a value, put it in \"quotes\".";
        }
        return null;
    }

    private static YNode convert(Node node, String file) {
        int line = lineOf(node);
        if (node.getAnchor().isPresent()) {
            throw new ScriptError(file, line, "anchors and aliases (&name, *name) are not part of this language.",
                    "Write the value out again where it is needed.");
        }
        if (node instanceof ScalarNode) {
            ScalarNode scalar = (ScalarNode) node;
            checkTag(scalar.getTag(), file, line);
            String value = scalar.getValue();
            boolean plain = scalar.isPlain();
            if (plain && (value.isEmpty() || value.equals("~") || value.equals("null"))) {
                return YNode.nothing(line);
            }
            return YNode.scalar(line, value, plain);
        }
        if (node instanceof SequenceNode) {
            checkTag(node.getTag(), file, line);
            List<YNode> items = new ArrayList<>();
            for (Node item : ((SequenceNode) node).getValue()) items.add(convert(item, file));
            return YNode.list(line, items);
        }
        if (node instanceof MappingNode) {
            checkTag(node.getTag(), file, line);
            Map<String, YNode> entries = new LinkedHashMap<>();
            Map<String, Integer> keyLines = new LinkedHashMap<>();
            for (NodeTuple tuple : ((MappingNode) node).getValue()) {
                Node keyNode = tuple.getKeyNode();
                int keyLine = lineOf(keyNode);
                if (!(keyNode instanceof ScalarNode)) {
                    throw new ScriptError(file, keyLine, "a key must be a single word or text, not a list or mapping.", null);
                }
                String key = ((ScalarNode) keyNode).getValue();
                if (entries.containsKey(key)) {
                    throw new ScriptError(file, keyLine, "\"" + key + "\" is written twice in the same block "
                            + "(first on line " + keyLines.get(key) + ").",
                            "Remove one of them, or start a new list item with a dash.");
                }
                entries.put(key, convert(tuple.getValueNode(), file));
                keyLines.put(key, keyLine);
            }
            return YNode.map(line, entries, keyLines);
        }
        throw new ScriptError(file, line, "unsupported YAML feature.", null);
    }

    private static void checkTag(Tag tag, String file, int line) {
        if (tag == null) return;
        if (tag.equals(Tag.STR) || tag.equals(Tag.INT) || tag.equals(Tag.FLOAT) || tag.equals(Tag.BOOL)
                || tag.equals(Tag.NULL) || tag.equals(Tag.MAP) || tag.equals(Tag.SEQ)) {
            return;
        }
        throw new ScriptError(file, line, "tags (" + tag.getValue() + ") are not part of this language.",
                "Remove the tag.");
    }

    private static int lineOf(Node node) {
        Optional<Mark> mark = node.getStartMark();
        return mark.isPresent() ? mark.get().getLine() + 1 : 0;
    }
}
