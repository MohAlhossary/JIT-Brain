# JIT Brain grammar (language version 1)

This file is the exact shape of the two files a team writes: the **script** (`.yaml`) and the
**mapping file** (`mapping.xml`). [LANGUAGE.md](LANGUAGE.md) explains what each word means; this
file says only where each word may appear.

It is also read by a program. The `ebnf` blocks below are parsed by the `jitbrain-utils` module,
which generates `jitbrain/core/.../lang/Language.java`: the lists of keys, words and attributes the
script reader and the mapping reader accept. After changing a block, run

```
gradlew :jitbrain-utils:generateLanguage
```

and commit the new `Language.java` with the grammar. A test fails while the two disagree.

- [Notation](#notation)
- [Words](#words)
- [Scripts](#scripts)
- [The mapping file](#the-mapping-file)
- [What the grammar does not say](#what-the-grammar-does-not-say)
- [What is generated from it](#what-is-generated-from-it)

## Notation

A script is YAML and a mapping file is XML, so the grammar describes **structure** (maps, lists,
elements) rather than characters. Each rule is `name = expression ;`.

| Written | Means |
|---|---|
| `a \| b` | either `a` or `b` |
| `( ... )` | grouping |
| `"word"`, `1`, `true` | exactly this word, number or truth value |
| `/regex/` | a word matching this Java regular expression |
| `number`, `text`, `bool` | any number, any text, `true` or `false` |
| `nothing` | an empty value: `stop:` with nothing after it |
| `{ "key": a, "key"?: b }` | a YAML map with these keys, in any order; `?` marks an optional key |
| `"key"?: b = 3` | an optional key and the value used when it is left out |
| `{ rule: a }` | one entry whose key matches `rule` (for example, a command defined in the mapping file) |
| `{ rule*: a }` | any number of entries whose keys match `rule` (for example, named points) |
| `{ ...rule }` | every key of the map `rule` may appear here too |
| `[ a* ]`, `[ a+ ]` | a YAML list of zero or more, or one or more, `a` |
| `[ a, b ]` | a YAML list of exactly these items |
| `<tag attr: a, attr?: b/>` | an XML element with these attributes and nothing inside |
| `<tag attr: a> child*` | an XML element with these attributes, holding any number of `child` elements |
| `# ...` | a comment; the comment just above a rule documents it in the generated Java |

## Words

```ebnf
# The language version: "jitbrain: 1" in a script, version="1" in a mapping file.
version = 1 ;

# A name of a point, a path, a step id, a device, a command, a condition or a parameter.
# The documentation asks for dashes; the reader also accepts underscores.
name = /[a-z][a-z0-9_-]*/ ;

# A length of time written as text: 2s, 0.5s, 500ms. A plain number counts as seconds.
duration = /(\d+\.?\d*|\.\d+)\s*(ms|s)?/ ;

# A time: a number of seconds, or a duration.
time = number | duration ;

# The id of another step, optionally with a delay: drive, or drive + 0.5s.
step-ref = /\s*[a-z][a-z0-9_-]*\s*(\+\s*(\d+\.?\d*|\.\d+)\s*(ms|s)?)?\s*/ ;

# A condition from the mapping file, optionally negated: shooter-ready, or not shooter-ready.
condition-ref = /\s*(not\s+)?[a-z][a-z0-9_-]*\s*/ ;
```

## Scripts

```ebnf
# A script: one YAML map. Only these keys may appear at the top.
script = {
    "jitbrain": version,
    "auto"?: text,
    "group"?: text,
    "then"?: text,
    "start": pose,
    "points"?: points,
    "paths"?: paths,
    "steps": steps
} ;

# A position and heading on the field: inches and degrees.
pose = { "x": number, "y": number, "heading": number } ;

# A field position in inches: {x: 60, y: 110} or [60, 110].
point = { "x": number, "y": number } | [ number, number ] ;

# A field position, or the name of an entry in "points".
point-or-name = point | name ;

# Named field positions.
points = { name*: point } | nothing ;

# Named paths, as the converter writes them.
paths = { name*: path } | nothing ;

# A path: a line or curve to a point, or several segments driven as one path.
path = {
        "from"?: point-or-name,
        "to": point-or-name,
        "curve"?: [ point-or-name* ],
        "through"?: [ point-or-name* ],
        "heading"?: heading = "tangent"
    }
    | {
        "from"?: point-or-name,
        "segments": [ path+ ],
        "heading"?: heading = "tangent"
    } ;

# How the heading changes along a path: one rule, or pieces that each cover part of the path.
heading = simple-heading | [ heading-piece+ ] ;

# One piece of a heading: used until this far along the path (0..1).
heading-piece = { "until": number, "heading": simple-heading } ;

# One heading rule.
simple-heading = "tangent" | "reverse-tangent"
    | { "tangent": (true | "forward" | "reverse"), "reverse"?: bool }
    | { "constant": number }
    | { "linear": [ number, number ], "reverse"?: bool }
    | { "facing": point-or-name, "reverse"?: bool } ;

# The steps, top to bottom.
steps = [ step* ] | nothing ;

# A step: a command alone (as "- stop"), a core command, or a command from the mapping file.
step = name | core-command | robot-command ;

# The commands every robot has, each with the rules any step may carry.
core-command = { "follow": follow, ...step-rule }
    | { "go-to": go-to, ...step-rule }
    | { "translate": translate, ...step-rule }
    | { "rotate": rotate, ...step-rule }
    | { "hold": hold, ...step-rule }
    | { "stop": stop, ...step-rule }
    | { "wait": wait, ...step-rule }
    | { "log": log, ...step-rule }
    | { "together": together, ...step-rule }
    | { "in-order": in-order, ...step-rule }
    | { "repeat": repeat, ...step-rule } ;

# A command defined by a command element in the mapping file.
robot-command = { command-name: command-args, ...step-rule } ;

# The name of a command element in the mapping file.
command-name = name ;

# A command's parameters: one value when it has one parameter, otherwise by name.
command-args = nothing | number | text | bool | { name*: (number | text | bool) } ;

# Keys a step may carry besides its command: when it starts, and how long it may wait or run.
step-rule = {
    "id"?: name,
    "start-after"?: step-refs,
    "start-with"?: step-refs,
    "before"?: name | [ name+ ],
    "at-time"?: time,
    "at-location"?: place,
    "when"?: condition-ref | [ condition-ref+ ],
    "wait-at-most"?: time,
    "run-at-most"?: time,
    "if-late"?: ("skip" | "run")
} ;

# One or more step ids, each optionally with a delay.
step-refs = step-ref | [ step-ref+ ] ;

# Where the robot must be for at-location.
place = path-place | field-place ;

# A point along a path: 0 is its start, 1 its end.
path-place = { "path": name, "progress": number } ;

# A field position, reached when the robot is within this many inches of it.
field-place = { "x": number, "y": number, "within"?: number = 3 }
    | { "point": name, "within"?: number = 3 } ;

# follow: the name of a path; by default the robot holds the end of it.
follow = name | { "path": name, "hold-end"?: bool = true } ;

# go-to: drive in a straight line to a point.
go-to = point-or-name
    | { "x": number, "y": number, "heading"?: number }
    | { "point": point-or-name, "heading"?: number } ;

# translate: move without turning, in robot directions or in field directions. A missing one is 0.
translate = { "forward"?: number, "left"?: number } | { "dx"?: number, "dy"?: number } ;

# rotate: turn on the spot, by an angle (counter-clockwise) or to a heading, in degrees.
rotate = number
    | { "by": number, "tolerance"?: number = 2 }
    | { "to": number, "tolerance"?: number = 2 } ;

# hold: keep still where the robot is, or at a pose.
hold = nothing | pose ;

# stop: stop the drivetrain.
stop = nothing ;

# wait: do nothing for a while.
wait = time ;

# log: show a message on the Driver Station.
log = text ;

# together: start all these steps at once; the step ends when all of them have.
together = steps ;

# in-order: these steps one after the other.
in-order = steps ;

# repeat: these steps a number of times (1 to 100).
repeat = { "times": number, "steps": steps } ;

# Words of the language itself, which a mapping file cannot use as command names.
reserved = script | core-command | step-rule ;
```

## The mapping file

```ebnf
# A mapping file: devices first or last, in any order.
mapping = <jitbrain version: version> mapping-item* ;

# What may appear inside the jitbrain element.
mapping-item = drive | device | hardware | condition | command ;

# The class that drives the robot. At most one; its id is "drive".
drive = <drive class: class-name/> ;

# Any Java class of the team's. "needs" lists the ids of earlier devices its constructor takes.
device = <device id: name, class: class-name, needs?: names/> ;

# A device from the Robot Configuration, used without any Java.
hardware = servo | motor | crservo ;

# A servo, by its name in the Robot Configuration.
servo = <servo id: name, config: text/> ;

# A motor, by its name in the Robot Configuration.
motor = <motor id: name, config: text/> ;

# A continuous-rotation servo, by its name in the Robot Configuration.
crservo = <crservo id: name, config: text/> ;

# A method without parameters that returns true or false.
condition = <condition name: name, device: name, method: java-name/> ;

# A script word that calls a method.
command = <command name: name, device: name, method: java-name, done-when?: name, cancel?: java-name> param* ;

# A parameter of a command's method, in the method's order.
param = <param name: name, type?: param-type = "double", min?: number, max?: number, default?: text> value* ;

# A named value of a parameter, so scripts can write "light: blue".
value = <value name: name, is: text/> ;

# The types a parameter can have.
param-type = "double" | "int" | "boolean" | "string" ;

# A Java class with its package: org.firstinspires.ftc.teamcode.WIC.Shooter.
class-name = /[A-Za-z_$][A-Za-z0-9_$]*(\.[A-Za-z_$][A-Za-z0-9_$]*)*/ ;

# A Java method name.
java-name = /[A-Za-z_$][A-Za-z0-9_$]*/ ;

# Device ids separated by spaces or commas.
names = /\s*[a-z][a-z0-9_-]*([\s,]+[a-z][a-z0-9_-]*)*\s*/ ;
```

## What the grammar does not say

The grammar gives the shape of each file. The readers also check things that need more than one
place in a file, or the other file, or the robot. Each is reported with its line at INIT:

- **Choices within a map:** a path has `curve` or `through`, not both; only the first segment
  may have `from`; a heading map has exactly one of `tangent`, `constant`, `linear`, `facing`;
  `rotate` has `by` or `to`; `go-to` and `at-location` have `point` or `x`/`y`; `translate`
  does not mix robot and field directions.
- **Ranges:** `until` grows from piece to piece and the last is 1; `progress` is from 0 to 1;
  `within` and `tolerance` are more than 0; `times` is a whole number from 1 to 100; a parameter's
  value is within its `min` and `max`.
- **Names that must exist:** points, paths, step ids, conditions, commands and their parameters
  in the script; devices and conditions in the mapping file; and, on the robot, the classes,
  methods and configured devices.
- **Names that must be unique:** ids in a script; devices, conditions, commands, parameters and
  values in the mapping file. A command cannot use a `reserved` word, and a condition cannot be
  called `not`.
- **Steps that conflict:** steps that wait for each other in a circle; two commands for the same
  mechanism that are certain to start at the same moment; `if-late` without `wait-at-most`.

[LANGUAGE.md](LANGUAGE.md#mistakes-that-are-caught-at-init) lists these as mistakes a team may see.

## What is generated from it

`jitbrain-utils` turns each rule into constants of `Language.java`. Names are the rule's name in
capitals, with dashes turned into underscores.

| A rule that is | Becomes |
|---|---|
| one number or word, like `version = 1` | the constant itself: `VERSION = 1` |
| a regular expression | `NAME_PATTERN`, the expression as a Java string |
| made of words (`"double" \| "int" ...`) | `PARAM_TYPE_WORDS`, the set of those words |
| made of maps | `PATH_KEYS`, every key written in those maps (keys brought in with `...` are left out) |
| made of elements, not an element itself | `HARDWARE_TAGS`, their tags |
| an element | an entry of `ATTRIBUTES` (tag to attributes) and, if it holds elements, of `CHILDREN` |
| an element whose tag differs from the rule's name | also `MAPPING_TAG = "jitbrain"` |

A rule made of other rules collects what those rules give: `reserved = script | core-command |
step-rule` becomes `RESERVED_KEYS`, every top-level key, core command and step rule. Every default
(`= 3`) becomes `DEFAULT_` and the key's name, such as `DEFAULT_WITHIN = 3.0`; one key cannot have
two different defaults.
