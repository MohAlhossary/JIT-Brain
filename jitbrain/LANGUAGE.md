# The JIT Brain script language

Language version 1.

A JIT Brain autonomous is two text files:

- a **script** (`something.yaml`) that says what the robot does, step by step;
- a **mapping file** (`mapping.xml`) that says what your robot's own words, such as `shoot-pollen`, mean.

The robot reads both when you press INIT. Nothing is compiled, so changing a script never needs
Android Studio. This document defines both files completely. If the reader and this document ever
disagree, that is a bug.

- [A complete example](#a-complete-example)
- [How to write the file](#how-to-write-the-file)
- [Sections of a script](#sections-of-a-script)
- [Paths](#paths)
- [Steps and commands](#steps-and-commands)
- [When a step starts](#when-a-step-starts)
- [Limits: how long to wait and how long to run](#limits-how-long-to-wait-and-how-long-to-run)
- [Blocks: together, in-order, repeat](#blocks-together-in-order-repeat)
- [What happens while the script runs](#what-happens-while-the-script-runs)
- [The mapping file](#the-mapping-file)
- [Mistakes that are caught at INIT](#mistakes-that-are-caught-at-init)
- [Grammar summary](#grammar-summary)

## A complete example

```yaml
jitbrain: 1
auto: Blue Near
start: {x: 56, y: 8, heading: 90}

paths:                          # written by the converter from your drawing
  path-1:
    from: {x: 56, y: 8}
    to: {x: 61.9295, y: 111.4667}
    curve: [[50.4479, 59.6892], [104.312, 11.7089], [126.6403, 7.4234], [118.9658, 118.6532], [110.5462, 110.7762]]
    heading: {linear: [90, 90]}

steps:                          # written by you
  - follow: path-1
    id: drive
  - spin-up: {rpm: 2500}        # a command from mapping.xml
    id: spin
    start-with: drive + 0.5s    # half a second after the drive starts
  - light: blue
    at-location: {path: path-1, progress: 0.8}
  - shoot-pollen: {count: 2}
    start-after: [drive, spin]  # after both have finished
    when: shooter-ready         # and only once the shooter is at speed
    wait-at-most: 2s            # give up waiting after 2 seconds...
    if-late: run                # ...and shoot anyway
    run-at-most: 3s             # never spend more than 3 seconds shooting
  - go-to: {x: 56, y: 30, heading: 90}
    at-time: 20s                # not before 20 seconds into the autonomous
```

## How to write the file

A script is YAML, restricted to the parts that are hard to get wrong.

- **Indent with spaces, two per level.** Tabs are refused.
- `key: value` needs the space after the colon.
- A list item starts with a dash and a space: `- follow: path-1`.
- `#` starts a comment that runs to the end of the line.
- Short lists and groups can go on one line: `[90, 180]` and `{x: 56, y: 8}`.
- Text only needs quotes when it contains `:` or `#`, or starts with a symbol: `log: "ready: shoot"`.
- Only `true` and `false` are true/false values. `yes`, `no`, `on` and `off` are plain text.

Refused on purpose, each with its own message: tabs for indentation, anchors and aliases (`&a`, `*a`),
tags (`!x`), several documents in one file (`---`), and the same key twice in one block.

**Units.** Distances are inches and angles are degrees. Positions use Pedro Pathing field coordinates,
the same numbers the Pedro Pathing Visualizer shows. A heading of 0 points along +x and angles grow
counter-clockwise.

**Times** are written `2s`, `0.5s` or `500ms`. A bare number means seconds.

**Names** (of paths, points, ids, commands) start with a lower-case letter and use only lower-case
letters, digits and dashes: `path-1`, `shoot-pollen`.

**Editor help.** `jitbrain.schema.json` describes the language to editors. In VS Code with the YAML
extension, put this as the first line of a script to get autocomplete and red underlines:

```yaml
# yaml-language-server: $schema=./jitbrain.schema.json
```

A schema that also knows your robot's commands is generated from your mapping file (see the README).

## Sections of a script

| Section | Required | Meaning |
|---|---|---|
| `jitbrain: 1` | yes | The language version. |
| `auto: Blue Near` | no | Name on the Driver Station. Default: the file name. |
| `group: Blue` | no | Group on the Driver Station. |
| `then: Cortex` | no | The TeleOp to preselect when this autonomous ends. |
| `start: {x, y, heading}` | yes | Where the robot is placed before PLAY. |
| `points:` | no | Named field points, e.g. `hive: {x: 72, y: 130}`. |
| `paths:` | no | Named paths. The converter writes this section from your drawing. |
| `steps:` | yes | What the robot does. |

Anything else at the top level is reported as a mistake.

A **point** is written `{x: 72, y: 130}` or `[72, 130]`. Wherever a point is expected (except inside
`points:` itself) you can also write the name of an entry in `points:`.

## Paths

```yaml
paths:
  to-hive:
    from: {x: 56, y: 8}        # optional
    to: {x: 60, y: 110}        # required
    curve: [[50, 60], [104, 12]]
    heading: {linear: [90, 180]}
```

| Key | Meaning |
|---|---|
| `to` | Where the path ends. Required. |
| `from` | Where it begins. Left out, the path begins wherever the robot is when the step starts. |
| `curve` | Bezier control points between start and end. Left out, the path is a straight line. |
| `through` | Points the path must pass through, instead of control points. Not together with `curve`. |
| `heading` | How the robot's heading changes along the path. Default: `tangent`. |
| `segments` | Several lines or curves driven as one path (see below). |

**Headings**

| Written as | Meaning |
|---|---|
| `tangent` | Face along the path. |
| `reverse-tangent` | Drive backwards along the path. |
| `{constant: 90}` | Keep one heading. |
| `{linear: [90, 180]}` | Turn evenly from the first heading to the second. |
| `{facing: {x: 72, y: 130}}` | Keep facing a field point (or a named point: `{facing: hive}`). |
| `reverse: true` | Added to `linear` or `facing`: face the opposite way. |

A heading can change part-way along a path. Give a list of pieces; each applies until the given
progress (0 = start of the path, 1 = end). The last piece must say `until: 1`.

```yaml
    heading:
      - {until: 0.4, heading: {constant: 90}}
      - {until: 1, heading: {facing: hive}}
```

**Compound paths.** `segments` joins several lines or curves into one path. Each segment starts where
the one before it ends, so only the first may have `from`. A `heading` on the compound path itself
applies to the whole path and replaces the segments' own headings.

```yaml
  sweep:
    from: {x: 20, y: 20}
    segments:
      - {to: {x: 40, y: 60}, heading: tangent}
      - {to: {x: 20, y: 100}, curve: [[60, 80]], heading: {constant: 180}}
```

## Steps and commands

`steps:` is a list. Each step is one **command**, plus optional rules about when it starts.

```yaml
  - follow: path-1       # the command and its value
    id: drive            # optional rules
```

A command that takes no value can be written `- stop:` or just `- stop`.

### Core commands

Every robot has these. The first six need a `<drive>` in the mapping file.

| Command | Example | What it does | Finished when |
|---|---|---|---|
| `follow` | `follow: path-1` | Drives a path from `paths:`. | The path is finished. |
| `go-to` | `go-to: {x: 56, y: 30, heading: 90}` | Drives a straight line from where the robot is to a place. | The robot arrives. |
| `translate` | `translate: {forward: 10, left: 0}` | Moves a distance without turning. | The robot arrives. |
| `rotate` | `rotate: 90` | Turns on the spot. | The heading is within tolerance. |
| `hold` | `hold:` | Holds a position against pushes. | Immediately. |
| `stop` | `stop:` | Lets go of the drive motors. | Immediately. |
| `wait` | `wait: 0.5s` | Does nothing for a while. | The time has passed. |
| `log` | `log: "shooting"` | Shows a message on the Driver Station. | Immediately. |
| `together` | see [Blocks](#blocks-together-in-order-repeat) | Starts several steps at once. | All of them are finished. |
| `in-order` | see [Blocks](#blocks-together-in-order-repeat) | Runs several steps one after another. | The last one is finished. |
| `repeat` | see [Blocks](#blocks-together-in-order-repeat) | Runs a list of steps several times. | The last pass is finished. |

Details:

- **`follow`** `follow: path-1`, or `follow: {path: path-1, hold-end: false}`. After the path the robot
  holds the end position; `hold-end: false` lets the motors go instead.
- **`go-to`** A point, a named point, or `{x, y, heading}` / `{point: hive, heading: 90}`. With `heading`
  the robot turns evenly on the way and arrives facing it. Without, it keeps the heading it has.
- **`translate`** `{forward: 10, left: 5}` uses the robot's own directions at the moment the step
  starts. `{dx: 10, dy: 5}` uses field directions. A missing value is 0. Negative numbers go the other way.
- **`rotate`** `rotate: 90` turns 90° counter-clockwise from the current heading; `rotate: -90` turns
  clockwise. `rotate: {to: 180}` turns to face 180°. `rotate: {by: 90, tolerance: 1}` changes how
  close counts as done (default 2°).
- **Where relative moves start from.** `translate`, `rotate: 90` and a `go-to` without `heading`
  count from where the robot was last *told* to be (the end of the path it followed, the heading it
  was told to turn to), not from what the sensors read at that instant. So `rotate: 90` four times
  ends facing exactly where it began, and small errors do not add up. The one exception: after a
  drive step was cut short or the drive was stopped, the next move counts from where the robot
  really is.
- **`hold`** Empty holds where the robot is now. `hold: {x: 56, y: 30, heading: 90}` holds a given pose.
  The robot keeps holding until another drive command.
- **`wait`** only delays the steps after it. Mechanisms keep doing what they were doing.

### Robot commands

Everything else, such as `shoot-pollen`, `spin-up` or `light`, exists because the mapping file defines
it. The mapping file also says which parameters a command has, their limits, and any named values.

```yaml
  - drop-pollen:                 # no parameters
  - light: blue                  # one parameter: its value can be written directly
  - spin-up: {rpm: 2500}         # parameters by name
```

A parameter with a default may be left out. A value outside the limits given in the mapping file is
reported at INIT, before the robot moves.

## When a step starts

**Default order: a step starts when the step above it has finished.** A step that carries one of the
timing rules below starts by that rule instead, without waiting for the step above.

| Rule | Example | The step starts... |
|---|---|---|
| `start-after` | `start-after: drive` | once the named step has finished. |
| `start-with` | `start-with: drive` | once the named step has started. |
| `at-time` | `at-time: 20s` | not earlier than this long after PLAY. |
| `at-location` | `at-location: {path: path-1, progress: 0.8}` | when the robot gets to a place. |
| `when` | `when: shooter-ready` | only once a condition from the mapping file is true. |
| `before` | `before: park` | (says something about the *other* step: `park` waits until this step has finished.) |

- **Naming steps.** `start-after`, `start-with` and `before` refer to a step by its `id`. Give that
  step `id: some-name`.
- **Delays.** `start-after` and `start-with` accept a delay: `start-with: drive + 0.5s` starts half a
  second after `drive` starts.
- **Several steps.** `start-after: [drive, spin]` waits for both. A delay can follow each:
  `[drive, spin + 0.2s]`.
- **Several rules on one step** must all be true.
- **`when` and `before` do not replace the default order.** A step with only `when:` still waits for
  the step above, then for the condition. `start-after`, `start-with`, `at-time` and `at-location` do
  replace it.
- **`when: not jammed`** waits for a condition to be false. `when: [shooter-ready, not jammed]` needs both.
- **`at-time` means "not earlier than".** It does not interrupt anything by itself.

**`at-location`** has two forms:

- `{path: path-1, progress: 0.8}`: the robot is following that path and is at least 80% along it.
  If the path ends first (for example because it was cut short), the rule counts as met at that
  moment, so the step is not left waiting forever.
- `{x: 72, y: 100, within: 4}` or `{point: hive, within: 4}`: the robot is within 4 inches of a field
  point. `within` defaults to 3.

**Running two mechanisms at once.** Either give the second step `start-with`, or put both in a
[`together`](#blocks-together-in-order-repeat) block:

```yaml
  - spin-up: {rpm: 2500}
    id: spin
  - light: blue
    start-with: spin
```

## Limits: how long to wait and how long to run

A step goes through up to three stages, and each wait can be limited so an autonomous cannot hang.

1. **Its turn comes.** The order rules are met: the default order, `start-after`, `start-with`,
   `before` and `at-time`.
2. **It waits for its conditions:** `when` and `at-location`.
3. **It runs.**

| Limit | Example | Meaning |
|---|---|---|
| `wait-at-most` | `wait-at-most: 2s` | The longest stage 2 may take, counted from the moment the step's turn came. |
| `if-late` | `if-late: run` | What to do when `wait-at-most` runs out. `skip` (the default) skips the step. `run` runs it anyway. |
| `run-at-most` | `run-at-most: 3s` | The longest stage 3 may take. Then the step is stopped. |

- A skipped or stopped step **counts as finished**, so the steps waiting for it carry on.
- `if-late` needs `wait-at-most` on the same step.
- When `run-at-most` stops a robot command, the command's `cancel` method from the mapping file is
  called. When it stops a drive command, the robot holds where it is.
- The Driver Station shows which steps were skipped, started late or cut short.

```yaml
  - shoot-pollen: {count: 2}
    when: shooter-ready
    wait-at-most: 2s      # wait up to 2 s for the shooter...
    if-late: run          # ...then shoot anyway rather than skip
    run-at-most: 3s
```

## Blocks: together, in-order, repeat

**`together`** starts all of its steps at the same moment and finishes when the last one has finished.

```yaml
  - together:
      - spin-up: {rpm: 2500}
      - light: blue
```

**`in-order`** runs its steps one after another. It is what `steps:` itself is, and is useful inside
`together`:

```yaml
  - together:
      - follow: path-1
      - in-order:
          - wait: 1s
          - spin-up: {rpm: 2500}
```

**`repeat`** runs a list of steps several times, one pass after another.

```yaml
  - repeat:
      times: 3
      steps:
        - shoot-pollen:
        - wait: 0.3s
```

Rules for blocks:

- A block can carry the same rules and limits as any step (`id`, `start-after`, `run-at-most`, ...).
- A step inside a block never starts before the block does, whatever its own rules say.
- `run-at-most` on a block stops every step in it that is running and skips those that have not started.
- An `id` inside a `repeat` belongs to one pass. Steps in the same pass can refer to it; steps outside
  the repeat cannot. Give the `repeat` itself an `id` to wait for the whole thing.

## What happens while the script runs

- **INIT.** The script and the mapping file are read and checked. If either has a mistake, the
  Driver Station shows every mistake with its line number and the autonomous refuses to run. The
  robot's position is set to `start`.
- **PLAY.** The clock for `at-time` starts. Every step waits for its own rules; steps that are ready
  run, and several can run at once.
- **One mechanism, one command.** If a step commands a mechanism that an earlier step is still using,
  the newer step takes over and the earlier one is marked as cut short. This is what makes
  "`go-to` the parking spot `at-time: 25s`, whatever else is going on" work.
- **If a command fails** (its Java method throws an error), the step is marked as failed, the message is
  shown, and the script carries on.
- **The end.** The autonomous is over when every step has finished. Mechanisms stay as the last
  command left them (a `follow` keeps holding its end position) until STOP.

## The mapping file

The mapping file connects the script's words to your robot's Java classes. It is written once per
robot; after that, changing what the robot does needs only the script.

```xml
<jitbrain version="1">
  <drive class="org.firstinspires.ftc.teamcode.WIC.Drivetrain"/>
  <device id="shooter" class="org.firstinspires.ftc.teamcode.WIC.Shooter"/>
  <servo id="rgb" config="rgbIndicator"/>

  <condition name="shooter-ready" device="shooter" method="atSpeed"/>

  <command name="spin-up" device="shooter" method="spinTo" done-when="shooter-ready" cancel="idle">
    <param name="rpm" type="double" min="0" max="6000"/>
  </command>

  <command name="light" device="rgb" method="setPosition">
    <param name="color" type="double">
      <value name="off" is="0.0"/>
      <value name="blue" is="0.611"/>
    </param>
  </command>
</jitbrain>
```

### Devices

| Element | Attributes | Meaning |
|---|---|---|
| `<drive>` | `class` | The class that drives the robot. Needed by `follow`, `go-to`, `translate`, `rotate`, `hold` and `stop`. At most one. Its id is `drive`. |
| `<device>` | `id`, `class`, optional `needs` | Any Java class of yours: a mechanism, or a class that combines several. |
| `<servo>` | `id`, `config` | A servo, by its name in the Robot Configuration. No Java needed. |
| `<motor>` | `id`, `config` | A motor, by its name in the Robot Configuration. No Java needed. |
| `<crservo>` | `id`, `config` | A continuous-rotation servo, by its name in the Robot Configuration. No Java needed. |

One object is created per device at every INIT, in the order the file lists them. A class's
constructor may ask for whatever it needs and JIT Brain fills it in by type: the hardware map, the
telemetry, the backend's own context object (on Mercurial, its `Context`), and any device listed
earlier in the file. So a class that combines mechanisms just takes them as constructor parameters.

`<device>` may also say `needs="intake shooter"`: the ids of the earlier devices its constructor
takes, in order. The robot does not need it (it fills constructors in by type). It is for
`jitbrain emit`, which cannot see your classes: without `needs` the emitted code creates each
device from one argument (the Mercurial `Context`), with `needs` from exactly the devices listed.

### Conditions

`<condition name="shooter-ready" device="shooter" method="atSpeed"/>` names a method that takes no
parameters and returns `true` or `false`. Scripts use the name in `when:`; commands use it in `done-when`.

### Commands

`<command name="..." device="..." method="...">` makes a script word that calls a method.

| Attribute | Meaning |
|---|---|
| `name` | The word used in scripts. It cannot be a word of the language itself (`follow`, `id`, `when`, ...). |
| `device` | The id of the device the method belongs to. |
| `method` | The method to call. Its parameters are the `<param>` elements, in the same order. |
| `done-when` | Optional. A condition; the step is finished once it is true. |
| `cancel` | Optional. A method without parameters that stops the command. Called when `run-at-most` runs out. |

**When is a command finished?**

- With `done-when`: when that condition becomes true.
- If the method returns a running action (on Mercurial, a continuation; on any backend, a JIT Brain
  `Action`): when that action finishes.
- Otherwise: immediately. The mechanism may well keep going (a motor keeps spinning); the *step* is
  simply done, and the next one starts.

### Parameters

`<param name="rpm" type="double" min="0" max="6000" default="2500"/>`

| Attribute | Meaning |
|---|---|
| `name` | The name used in scripts. |
| `type` | `double` (the default), `int`, `boolean` or `string`. Must match the Java method's parameter. |
| `min`, `max` | Optional limits for numbers, checked at INIT. |
| `default` | Optional. Makes the parameter optional in scripts. May be one of the named values. |

Inside a `<param>`, `<value name="blue" is="0.611"/>` gives a value a name, so scripts can say
`light: blue`. A plain value still works: `light: 0.5`.

## Mistakes that are caught at INIT

Every one is reported with the file, the line and, where there is an obvious fix, a suggestion such
as `line 14: unknown command "shot". Did you mean "shoot-pollen"?`

- Text that is not valid YAML or XML, tabs, and the other refused YAML features.
- Unknown sections, commands, parameters, conditions, paths, points and ids.
- Missing required values, values of the wrong kind, and numbers outside their limits.
- Two commands in one step; the same id twice.
- **Steps that wait for each other in a circle** (A after B, B after A), including a step that waits
  for the block it is inside to finish.
- **Two commands for the same mechanism that are certain to start at the same moment**, for example
  two drive commands in one `together` block.
- `at-location` on a path that no step follows; `if-late` without `wait-at-most`.
- A drive command when the mapping file has no `<drive>`.
- On the robot only: a class, method or configured device that does not exist.

Warnings do not stop the autonomous: an empty `steps:` list, and `wait-at-most` on a step with nothing
to wait for.

## Grammar summary

```
script      = jitbrain  [auto] [group] [then]  start  [points] [paths]  steps
start       = {x: number, y: number, heading: number}
points      = { name: point }
paths       = { name: path }
path        = {to: point, [from: point], [curve: [point...] | through: [point...]], [heading: heading]}
            | {segments: [path...], [from: point], [heading: heading]}
heading     = simple | [ {until: 0..1, heading: simple} ... ]
simple      = tangent | reverse-tangent | {constant: deg} | {linear: [deg, deg], [reverse: bool]}
            | {facing: point, [reverse: bool]}
point       = {x: number, y: number} | [number, number] | name
steps       = [ step... ]
step        = command-name                        (a command without a value)
            | {command-name: value, rule...}
rule        = id: name
            | start-after: refs | start-with: refs | before: names
            | at-time: time | at-location: place | when: conditions
            | wait-at-most: time | if-late: skip|run | run-at-most: time
refs        = ref | [ref...]
ref         = name | name + time
place       = {path: name, progress: 0..1} | {x: number, y: number, [within: inches]}
            | {point: name, [within: inches]}
conditions  = condition | [condition...]
condition   = name | not name
time        = number | number s | number ms
name        = lower-case letter, then lower-case letters, digits or dashes

core commands
  follow: name | {path: name, [hold-end: bool]}
  go-to: point | {x, y, [heading]} | {point: name, [heading]}
  translate: {[forward: in], [left: in]} | {[dx: in], [dy: in]}
  rotate: deg | {by: deg | to: deg, [tolerance: deg]}
  hold: (nothing) | {x, y, heading}
  stop: (nothing)
  wait: time
  log: text
  together: steps
  in-order: steps
  repeat: {times: 1..100, steps: steps}
```

**Versioning.** `jitbrain: 1` at the top of a script and `version="1"` in a mapping file name this
version of the language. A later version that changes the meaning of existing scripts will use a new
number, and JIT Brain will say so rather than run an old script differently.
