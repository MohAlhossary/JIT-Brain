package io.github.wicrobotics.jitbrain.mapping;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.SAXParserFactory;

import io.github.wicrobotics.jitbrain.lang.Language;
import io.github.wicrobotics.jitbrain.util.Names;
import io.github.wicrobotics.jitbrain.util.Problems;
import io.github.wicrobotics.jitbrain.util.ScriptError;

/** Reads and checks a mapping file. Every mistake is reported with its line number. */
public final class MappingReader {
    private MappingReader() {}

    private static final List<String> HARDWARE = Arrays.asList("servo", "motor", "crservo");

    /** @throws ScriptError listing every problem found */
    public static Mapping read(String xml, String file) {
        Problems problems = new Problems(file);
        Element root = parse(xml, file);
        Mapping mapping = new Mapping();
        mapping.file = file;

        if (!root.name.equals("jitbrain")) {
            problems.error(root.line, "the outermost element must be <jitbrain>, not <" + root.name + ">.");
            problems.throwIfErrors();
        }
        String version = root.attrs.get("version");
        if (version == null) {
            problems.error(root.line, "<jitbrain> needs a version.", "Write <jitbrain version=\"" + Language.VERSION + "\">.");
        } else if (!version.equals(String.valueOf(Language.VERSION))) {
            problems.error(root.line, "this mapping file is version " + version + ", but this JIT Brain reads version "
                    + Language.VERSION + ".");
        }

        // Devices first, so commands and conditions can be checked against them wherever they appear.
        for (Element e : root.children) {
            if (e.name.equals("drive")) readDevice(e, "drive", mapping, problems);
            else if (e.name.equals("device") || HARDWARE.contains(e.name)) readDevice(e, null, mapping, problems);
        }
        for (Element e : root.children) {
            if (e.name.equals("condition")) readCondition(e, mapping, problems);
        }
        for (Element e : root.children) {
            switch (e.name) {
                case "drive": case "device": case "servo": case "motor": case "crservo": case "condition":
                    break;
                case "command":
                    readCommand(e, mapping, problems);
                    break;
                default:
                    problems.error(e.line, "unknown element <" + e.name + ">.",
                            Names.didYouMean(e.name, Arrays.asList("drive", "device", "servo", "motor", "crservo",
                                    "condition", "command")));
            }
        }
        problems.throwIfErrors();
        return mapping;
    }

    private static void readDevice(Element e, String fixedId, Mapping mapping, Problems problems) {
        boolean hardware = HARDWARE.contains(e.name);
        checkAttrs(e, problems, fixedId != null ? new String[]{"class"}
                : hardware ? new String[]{"id", "config"} : new String[]{"id", "class", "needs"});
        String id = fixedId != null ? fixedId : required(e, "id", problems);
        String className = hardware ? null : required(e, "class", problems);
        String config = hardware ? required(e, "config", problems) : null;
        if (id == null) return;
        if (fixedId == null && id.equals("drive")) {
            problems.error(e.line, "the id \"drive\" is reserved for the <drive> element.");
            return;
        }
        if (!Names.isName(id)) {
            problems.error(e.line, "\"" + id + "\" is not a valid id.", NAME_RULE);
            return;
        }
        if (mapping.devices.containsKey(id)) {
            problems.error(e.line, fixedId != null ? "there can be only one <drive>."
                    : "the device id \"" + id + "\" is used twice (first on line " + mapping.devices.get(id).line + ").");
            return;
        }
        List<String> needs = new ArrayList<>();
        String listed = hardware || fixedId != null ? null : e.attrs.get("needs");
        if (listed != null) {
            for (String other : listed.trim().split("[\\s,]+")) {
                if (other.isEmpty()) continue;
                if (!mapping.devices.containsKey(other)) {
                    problems.error(e.line, "needs names \"" + other + "\", which is not a device defined above this line.",
                            Names.didYouMean(other, mapping.devices.keySet()));
                } else {
                    needs.add(other);
                }
            }
        }
        mapping.devices.put(id, new DeviceDef(id, e.name, className, config, e.line, needs));
    }

    private static void readCondition(Element e, Mapping mapping, Problems problems) {
        checkAttrs(e, problems, "name", "device", "method");
        String name = required(e, "name", problems);
        String device = required(e, "device", problems);
        String method = required(e, "method", problems);
        if (name == null) return;
        if (!Names.isName(name)) {
            problems.error(e.line, "\"" + name + "\" is not a valid condition name.", NAME_RULE);
            return;
        }
        if (name.equals("not")) {
            problems.error(e.line, "a condition cannot be called \"not\".");
            return;
        }
        if (mapping.conditions.containsKey(name)) {
            problems.error(e.line, "the condition \"" + name + "\" is defined twice (first on line "
                    + mapping.conditions.get(name).line + ").");
            return;
        }
        checkDevice(device, e, mapping, problems);
        mapping.conditions.put(name, new ConditionDef(name, device, method, e.line));
    }

    private static void readCommand(Element e, Mapping mapping, Problems problems) {
        checkAttrs(e, problems, "name", "device", "method", "done-when", "cancel");
        String name = required(e, "name", problems);
        String device = required(e, "device", problems);
        String method = required(e, "method", problems);
        String doneWhen = e.attrs.get("done-when");
        String cancel = e.attrs.get("cancel");

        List<ParamDef> params = new ArrayList<>();
        for (Element p : e.children) {
            if (!p.name.equals("param")) {
                problems.error(p.line, "unknown element <" + p.name + "> inside <command>.", "Only <param> goes here.");
                continue;
            }
            ParamDef param = readParam(p, problems);
            if (param == null) continue;
            for (ParamDef other : params) {
                if (other.name.equals(param.name)) {
                    problems.error(p.line, "the parameter \"" + param.name + "\" is defined twice.");
                    param = null;
                    break;
                }
            }
            if (param != null) params.add(param);
        }

        if (name == null) return;
        if (!Names.isName(name)) {
            problems.error(e.line, "\"" + name + "\" is not a valid command name.", NAME_RULE);
            return;
        }
        if (Language.isReserved(name)) {
            problems.error(e.line, "\"" + name + "\" is a word of the language itself and cannot be a command name.",
                    "Pick another name.");
            return;
        }
        if (mapping.commands.containsKey(name)) {
            problems.error(e.line, "the command \"" + name + "\" is defined twice (first on line "
                    + mapping.commands.get(name).line + ").");
            return;
        }
        checkDevice(device, e, mapping, problems);
        if (doneWhen != null && !mapping.conditions.containsKey(doneWhen)) {
            problems.error(e.line, "done-when names the condition \"" + doneWhen + "\", which is not defined.",
                    Names.didYouMean(doneWhen, mapping.conditions.keySet()));
        }
        mapping.commands.put(name, new CommandDef(name, device, method, doneWhen, cancel, params, e.line));
    }

    private static ParamDef readParam(Element p, Problems problems) {
        checkAttrs(p, problems, "name", "type", "min", "max", "default");
        String name = required(p, "name", problems);
        String type = p.attrs.get("type");
        if (type == null) type = "double";
        if (!Language.PARAM_TYPES.contains(type)) {
            problems.error(p.line, "unknown parameter type \"" + type + "\".",
                    "Use one of: " + Names.join(Language.PARAM_TYPES) + ".");
            return null;
        }
        boolean numeric = type.equals("double") || type.equals("int");
        Double min = limit(p, "min", numeric, problems);
        Double max = limit(p, "max", numeric, problems);
        if (min != null && max != null && min > max) {
            problems.error(p.line, "min (" + p.attrs.get("min") + ") is larger than max (" + p.attrs.get("max") + ").");
        }

        Map<String, Object> values = new LinkedHashMap<>();
        for (Element v : p.children) {
            if (!v.name.equals("value")) {
                problems.error(v.line, "unknown element <" + v.name + "> inside <param>.", "Only <value> goes here.");
                continue;
            }
            checkAttrs(v, problems, "name", "is");
            String vName = required(v, "name", problems);
            String is = required(v, "is", problems);
            if (vName == null || is == null) continue;
            Object converted = ParamDef.convert(type, is);
            if (converted == null) {
                problems.error(v.line, "\"" + is + "\" is not a valid " + type + " for the value \"" + vName + "\".");
            } else if (values.containsKey(vName)) {
                problems.error(v.line, "the value \"" + vName + "\" is defined twice.");
            } else {
                String range = outOfRange(converted, min, max);
                if (range != null) problems.error(v.line, "the value \"" + vName + "\" (" + is + ") is " + range + ".");
                values.put(vName, converted);
            }
        }

        Object defaultValue = null;
        String def = p.attrs.get("default");
        if (def != null) {
            defaultValue = values.containsKey(def) ? values.get(def) : ParamDef.convert(type, def);
            if (defaultValue == null) {
                problems.error(p.line, "the default \"" + def + "\" is not a valid " + type + ".");
            } else {
                String range = outOfRange(defaultValue, min, max);
                if (range != null) problems.error(p.line, "the default (" + def + ") is " + range + ".");
            }
        }
        if (name == null) return null;
        if (!Names.isName(name)) {
            problems.error(p.line, "\"" + name + "\" is not a valid parameter name.", NAME_RULE);
            return null;
        }
        return new ParamDef(name, type, min, max, defaultValue, values, p.line);
    }

    /** "below the minimum 0" / "above the maximum 6000", or null when the value is in range. */
    public static String outOfRange(Object value, Double min, Double max) {
        if (!(value instanceof Number)) return null;
        double d = ((Number) value).doubleValue();
        if (min != null && d < min) return "below the minimum " + trim(min);
        if (max != null && d > max) return "above the maximum " + trim(max);
        return null;
    }

    private static String trim(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    private static Double limit(Element p, String attr, boolean numeric, Problems problems) {
        String text = p.attrs.get(attr);
        if (text == null) return null;
        if (!numeric) {
            problems.error(p.line, attr + " only applies to double and int parameters.");
            return null;
        }
        try {
            return Double.valueOf(text.trim());
        } catch (NumberFormatException ex) {
            problems.error(p.line, attr + "=\"" + text + "\" is not a number.");
            return null;
        }
    }

    private static void checkDevice(String device, Element e, Mapping mapping, Problems problems) {
        if (device != null && !mapping.devices.containsKey(device)) {
            problems.error(e.line, "the device \"" + device + "\" is not defined.",
                    Names.didYouMean(device, mapping.devices.keySet()));
        }
    }

    private static String required(Element e, String attr, Problems problems) {
        String value = e.attrs.get(attr);
        if (value == null || value.trim().isEmpty()) {
            problems.error(e.line, "<" + e.name + "> needs " + attr + "=\"...\".");
            return null;
        }
        return value.trim();
    }

    private static void checkAttrs(Element e, Problems problems, String... allowed) {
        List<String> ok = Arrays.asList(allowed);
        for (String attr : e.attrs.keySet()) {
            if (!ok.contains(attr)) {
                problems.error(e.line, "<" + e.name + "> has no attribute \"" + attr + "\".", Names.didYouMean(attr, ok));
            }
        }
    }

    private static final String NAME_RULE =
            "Names start with a lower-case letter and use only lower-case letters, digits and dashes.";

    // ---- a tiny element tree that remembers line numbers ----

    private static final class Element {
        final String name;
        final int line;
        final Map<String, String> attrs = new LinkedHashMap<>();
        final List<Element> children = new ArrayList<>();

        Element(String name, int line) {
            this.name = name;
            this.line = line;
        }
    }

    private static Element parse(String xml, final String file) {
        final Element[] root = new Element[1];
        final List<Element> stack = new ArrayList<>();
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(false);
            factory.newSAXParser().parse(new InputSource(new StringReader(xml)), new DefaultHandler() {
                private Locator locator;

                @Override
                public void setDocumentLocator(Locator locator) {
                    this.locator = locator;
                }

                @Override
                public void startElement(String uri, String localName, String qName, Attributes attributes) {
                    Element e = new Element(qName, locator == null ? 0 : locator.getLineNumber());
                    for (int i = 0; i < attributes.getLength(); i++) {
                        e.attrs.put(attributes.getQName(i), attributes.getValue(i));
                    }
                    if (stack.isEmpty()) root[0] = e;
                    else stack.get(stack.size() - 1).children.add(e);
                    stack.add(e);
                }

                @Override
                public void endElement(String uri, String localName, String qName) {
                    stack.remove(stack.size() - 1);
                }
            });
        } catch (SAXParseException e) {
            throw new ScriptError(file, e.getLineNumber(), "this is not valid XML: " + e.getMessage(),
                    "Check that every < has a matching > and every element is closed.");
        } catch (SAXException e) {
            throw new ScriptError(file, 0, "this is not valid XML: " + e.getMessage(), null);
        } catch (Exception e) {
            throw new ScriptError(file, 0, "the mapping file could not be read: " + e, null);
        }
        if (root[0] == null) throw new ScriptError(file, 0, "the mapping file is empty.", null);
        return root[0];
    }
}
