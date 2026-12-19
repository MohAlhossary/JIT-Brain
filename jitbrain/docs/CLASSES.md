# JIT Brain: every package, class and interface

What each one is for, and how it relates to the design that was reviewed before the build
(the plan and its class diagrams 2a and 2b; "the original design" below).

## The short version

The original design named **37** library classes. The library now has **65**: 59 that run or
check scripts, and 6 in `jitbrain-utils`, a tool that generates `Language` from the grammar.

- **31 of the 37 are there under the same name** and do the same job.
- **3 were renamed**, **1 was replaced by two classes**, **1 was dropped**, **1 is still not written**.
- **30 are new** besides `jitbrain-utils`. None of them adds a feature the plan did not have. They are parts the plan
  described as behaviour without naming a class for it:

| Why the class exists | Count | Classes |
|---|---|---|
| Reading text files and reporting mistakes with line numbers | 7 | `YamlParser`, `YNode`, `Json`, `JsonWriter`, `Names`, `Problem`, `Problems` |
| The engine that replaced `StepCompiler` | 6 | `PlanRun`, `PlanProcess`, `Action`, `Actions`, `Robot`, `Progress` |
| Running without Mercurial (step 7 of the plan, which named no classes) | 4 | `PedroDrive`, `FtcLoop`, `FtcScripts`, `Periodic` |
| Files on the robot, split out of `ScriptRegistrar` | 3 | `ScriptFolder`, `FtcFiles`, `FtcHardware` |
| Plan deliverables that turned out to need code | 3 | `Language`, `SchemaWriter`, `Main` |
| Small value types | 3 | `Point`, `Pose`, `HeadingSpec` |
| Support for the emitters | 2 | `Routine`, `SourceEmitter` |
| Mercurial extras | 2 | `ContinuationAdapter`, `EveryLoop` |

## What became of each name in the original design

| Original design | Now | What happened |
|---|---|---|
| `VisualizerConverter` | `convert.VisualizerConverter` | same |
| `Script` | (no class) | **dropped**: a script is only a text file; it is read straight into a `Plan` |
| `ScriptReader` | `lang.ScriptReader` | same |
| `ScriptError` | `util.ScriptError` | same |
| `MappingReader`, `Mapping`, `DeviceDef`, `CommandDef`, `ParamDef`, `ConditionDef` | `mapping.*` | same |
| `Plan`, `PathSpec`, `Step` | `plan.*` | same |
| `Constraint` with `After`, `With`, `AtLocation`, `AtTime`, `When` | `plan.Constraint` and its five inner classes | same; the five are now nested inside `Constraint` |
| `Emitter` and the four emitters | `emit.*` | same |
| `Backend`, `Clock`, `DriveAdapter`, `Localizer`, `DriveOutput` | `runtime.*` | same |
| `PathGeometry` | `geometry.PathGeometry` | same |
| `DeviceRegistry` | `runtime.DeviceRegistry` | same |
| `MercurialBackend` | `mercurial.MercurialBackend` | same |
| `ScriptRegistrar` | `mercurial.JitBrain` | **renamed**; its file handling was split off into `ScriptFolder` and `FtcFiles` |
| `StepCompiler` | `runtime.PlanRun` + `mercurial.PlanProcess` | **replaced**: steps are no longer compiled into one Mercurial fiber each; one engine moves all steps on every loop |
| `PedroPathBuilder` | `pedro.PedroPaths` | **renamed** |
| `StandaloneBackend` | `runtime.LoopBackend` | **renamed**, and already written instead of "later" |
| `BuiltInFollower` | (no class) | **not written** |

## Module `jitbrain-core`

Plain Java. Imports neither Mercurial, Pedro Pathing nor the FTC SDK.

### Package `convert`: from a drawing to a script

| Type | Kind | What it does | Original design |
|---|---|---|---|
| `VisualizerConverter` | class | Turns a Pedro Pathing Visualizer file into a script, or refreshes the `paths:` of an existing script without touching its steps. | same |

### Package `lang`: the script language

| Type | Kind | What it does | Original design |
|---|---|---|---|
| `ScriptReader` | class | Reads a script, checks it against the mapping, and produces a `Plan`. All mistakes are found here. | same |
| `Language` | class | The fixed words of the language and the mapping file: keys, words, attributes, defaults. **Generated** from `GRAMMAR.md` by `jitbrain-utils`; the readers check keys and attributes against it. | new; split from `ScriptReader` |
| `SchemaWriter` | class | Writes the JSON Schema that lets an editor complete and check a script while it is typed. | new; the plan listed the schema file, not a class to write it |

### Package `plan`: a script after it has been checked

| Type | Kind | What it does | Original design |
|---|---|---|---|
| `Plan` | class | The whole checked script: name, start pose, paths, steps. | same |
| `PathSpec` | class | One named path: its points and how the heading changes. | same |
| `HeadingSpec` | class | How the heading changes along a path (constant, tangent, linear, piecewise). | new; split from `PathSpec`, where it was the field `heading` |
| `Step` | class | One step: command, arguments, constraints, limits, sub-steps. | same |
| `Constraint` | abstract class | One rule about when a step may start. Inner classes `After`, `With`, `AtTime`, `AtLocation`, `When`. | same; `before: B` is stored as an `After` on step B, as planned |

### Package `mapping`: the mapping file after it has been checked

| Type | Kind | What it does | Original design |
|---|---|---|---|
| `MappingReader` | class | Reads and checks `mapping.xml`. | same |
| `Mapping` | class | The checked mapping: devices, conditions, commands. | same |
| `DeviceDef` | class | One device line: an id and the Java class (or hardware name) behind it. | same |
| `CommandDef` | class | One command: its script name and the method it calls. | same |
| `ParamDef` | class | One parameter of a command: name, type, range, default. | same |
| `ConditionDef` | class | One named condition: the method that answers yes or no. | same |

### Package `geometry`: path maths

| Type | Kind | What it does | Original design |
|---|---|---|---|
| `PathGeometry` | class | The shape of a path as plain maths: point and heading at any progress, length, nearest progress to a point. | same |
| `Point` | class | A field position in inches. | new; the plan used Pedro's own type, which the core may not import |
| `Pose` | class | A position plus a heading. | new; same reason |

### Package `runtime`: running a plan

| Type | Kind | What it does | Original design |
|---|---|---|---|
| `PlanRun` | class | The engine. One run of a plan: on every loop it starts the steps whose constraints are met and stops those out of time. | new; replaces `StepCompiler` |
| `Robot` | interface | Everything the engine touches on a robot: the drive, the commands, the conditions. | new; split from `DeviceRegistry` so tests can use a pretend robot |
| `DeviceRegistry` | class | The real `Robot`: creates the objects named in the mapping and calls their methods. | same |
| `Action` | interface | Something a command started that takes time; says when it is done and can be cancelled. | new; in the plan a command was Mercurial code, which did this itself |
| `Actions` | class | Turns whatever a command method returned into an `Action`. | new; helper of `Action` |
| `Progress` | class | Three lines of text describing a run, for the Driver Station. | new; was a duty of `MercurialBackend` |
| `Backend` | interface | Something that can run a plan on a robot. | same |
| `LoopBackend` | class | A `Backend` that is just a loop: update the devices, move the engine on, repeat until STOP. | renamed from `StandaloneBackend` |
| `DriveAdapter` | interface | What the engine needs from a drivetrain: follow, hold, stop, pose, progress. | same |
| `Clock` | interface | A source of time (real on the robot, pretend in tests). | same |
| `Periodic` | interface | A device that has work to do on every loop. | new; Mercurial did this for its own state machines, a plain loop has to be told |
| `Localizer` | interface | Where the robot is, from its sensors. Nothing uses it yet. | same; waits for `BuiltInFollower` |
| `DriveOutput` | interface | Forward, strafe, turn. Nothing uses it yet. | same; waits for `BuiltInFollower` |

### Package `routine`: an autonomous written in Java

| Type | Kind | What it does | Original design |
|---|---|---|---|
| `Routine` | class | The script language as Java methods, running on the same engine. Emitted code is written with it, and `Midbrain` builds its game actions with it. | new; the plan's emitter was to print raw Mercurial code |

### Package `emit`: from a script to source code

| Type | Kind | What it does | Original design |
|---|---|---|---|
| `Emitter` | interface | Writes a plan as source code. | same |
| `SourceEmitter` | class | Does the actual writing; knows two languages (Java, Kotlin) and two targets (Mercurial, plain OpMode). | new; shared part of the four emitters |
| `MercurialJavaEmitter`, `MercurialKotlinEmitter`, `PedroJavaEmitter`, `PedroKotlinEmitter` | classes | One choice of language and target each; a few lines apiece. | same |

### Package `files`: the script folder

| Type | Kind | What it does | Original design |
|---|---|---|---|
| `ScriptFolder` | class | The folder that holds scripts, mapping and drawings: installs shipped defaults without losing robot-side edits, converts new drawings, lists scripts, loads one. | new; split from `ScriptRegistrar` so it can be tested on a laptop |

### Package `cli`: the command line

| Type | Kind | What it does | Original design |
|---|---|---|---|
| `Main` | class | `convert`, `check`, `emit`, `schema` on a computer. | new; the plan had these as actions with no home |

### Packages `yaml`, `json`, `util`: plumbing

| Type | Kind | What it does | Original design |
|---|---|---|---|
| `yaml.YamlParser` | class | Reads the YAML subset scripts use, keeping line numbers. | new |
| `yaml.YNode` | class | One value of a script with the line it came from. | new |
| `json.Json` | class | Reads Visualizer files. | new |
| `json.JsonWriter` | class | Writes the schema file. | new |
| `util.ScriptError` | exception | Thrown when a script or mapping cannot be used; carries every problem found. | same |
| `util.Problem` | class | One mistake: file, line, message, suggestion. | new; was the fields of `ScriptError` |
| `util.Problems` | class | Collects problems so one pass reports all of them. | new |
| `util.Names` | class | "Did you mean" suggestions. | new |

## Module `jitbrain-pedro`

The only library module that imports Pedro Pathing.

| Type | Kind | What it does | Original design |
|---|---|---|---|
| `PedroPaths` | class | Translates a core path into a Pedro `Path`, and poses both ways. | renamed from `PedroPathBuilder` |
| `PedroDrive` | class | A `DriveAdapter` on Pedro's own `Follower`, for robots without Mercurial. | new; plan step 7, "direct Pedro without Mercurial" |

## Module `jitbrain-ftc`

Needs the FTC SDK but not Mercurial. Not in the original design as a module; everything here was
going to live in `jitbrain-mercurial`.

| Type | Kind | What it does | Original design |
|---|---|---|---|
| `FtcFiles` | class | Where the files are on a Control Hub, copying the app's defaults there, and showing a script mistake on the Driver Station. | new; split from `ScriptRegistrar` |
| `FtcHardware` | class | Finds motors and servos in the Robot Configuration for `DeviceRegistry`. | new; split from `DeviceRegistry`, which may not import the FTC SDK |
| `FtcScripts` | class | Puts one autonomous entry on the Driver Station per script, each a plain `LinearOpMode`. | new; the no-Mercurial twin of `ScriptRegistrar` |
| `FtcLoop` | class | What such an OpMode runs: INIT, wait for PLAY, then `LoopBackend`. | new; the FTC half of `StandaloneBackend` |

## Module `jitbrain-mercurial`

The only library module that imports MercurialFTC.

| Type | Kind | What it does | Original design |
|---|---|---|---|
| `JitBrain` | class | The entry point: registers one Mercurial program per script. | renamed from `ScriptRegistrar` |
| `MercurialBackend` | class | Runs a plan (or a `Routine`) inside a Mercurial program. | same |
| `PlanProcess` | class | The Mercurial state machine that moves the engine on at every scheduler poll. | new; replaces `StepCompiler` together with `PlanRun` |
| `ContinuationAdapter` | class | Lets a command method return Mercurial code instead of an `Action`. | new; what is left of "commands are Mercurial code" |
| `EveryLoop` | class | Runs a piece of code once per loop; used by TeleOp. | new |

## Module `jitbrain-utils`

A tool for whoever changes the language; it is not in the robot app. It depends on nothing, not
even `jitbrain-core`, so it still runs when a grammar change has left `Language` out of date.

| Type | Kind | What it does | Original design |
|---|---|---|---|
| `Grammar` | class | The grammar as data: rules, and the kinds of expression (map, list, element, word, pattern, choice, rule name). | new |
| `GrammarParser` | class | Reads the `ebnf` blocks of `GRAMMAR.md` into a `Grammar`. | new |
| `GrammarChecker` | class | Finds mistakes the parser cannot see: unknown rules, a key twice, a bad regular expression, two defaults for one key. | new |
| `GrammarError` | class | A mistake in the grammar, with its line. | new |
| `LanguageGenerator` | class | Writes `Language.java` from a `Grammar`. | new |
| `Main` | class | `generate` and `check`, run by Gradle as `generateLanguage` and `checkGrammar`. | new |

The original design had a "grammar summary" written by hand; it now lives in `GRAMMAR.md` and is
the source of `Language`.

## TeamCode (the BIOBUZZ robot)

| Type | Kind | What it does | Original design |
|---|---|---|---|
| `Drivetrain` | class | The drive, on Mercurial's follower; implements `DriveAdapter`. | same (existed; extended) |
| `Intake`, `Elevator`, `Sorter` | classes | One per mechanism. | same |
| `Shooter` | class | Flywheels with speed control. | same; grown from `Flywheel` as planned |
| `brain.Midbrain` | class | Owns the mechanisms and provides the four game actions. | same |
| `brain.Cortex` | class | The TeleOp program. | same |
| `controlschemes.ControlScheme` | abstract class | Turns gamepad input into robot actions. | same ("a control scheme") |
| `controlschemes.DefaultControlScheme` | class | The default button layout. | same |
| `Settings` | class | Reads `robot.properties`: names, positions, speeds, timings. | same ("a config file") |
| `Parts` | class | Finds a mechanism's motors or servos by the names in `robot.properties`, and lets tests use pretend ones. | new |
| `AutoPathScript` | class | `auto-path.yaml` written out by the emitter. | new; output of the emitter |
| `AutoPath`, `AutoPathMerc`, `DrivetrainMgr`, `Flywheel`, `PanelsMercurialCompat` | classes | Were there before JIT Brain. `Flywheel` is now used only by `AutoPathMerc`. | not part of the design |

## Where it could be made smaller

Nothing here is decided; these are the places where classes could be merged if the count matters
more than the separation.

| Change | Classes removed | Cost |
|---|---|---|
| Delete `Localizer` and `DriveOutput` until the built-in follower is written | 2 | none today |
| Replace the four emitter classes by `SourceEmitter` with its two choices | 4 | they were in the original design by name |
| Fold `Actions` into `Action`, and `Progress` into `PlanRun` | 2 | larger files |
| Fold `Language` into `ScriptReader` | 1 | no longer possible without giving up generating it from the grammar |
| Fold `Problems` into `Problem` | 1 | none |
