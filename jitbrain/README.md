# JIT Brain

Run an FTC autonomous from two text files, with no Java to write and nothing to rebuild:

- a **script** (`*.yaml`): the path drawn in the [Pedro Pathing Visualizer](https://visualizer.pedropathing.com) plus the steps to do along it;
- a **mapping file** (`mapping.xml`): which Java method each script command runs.

The robot reads both when INIT is pressed ("JIT" here means "at run time"). A mistake in either
file is listed on the Driver Station with its line number and a suggestion, and the robot does not move.

- [LANGUAGE.md](LANGUAGE.md) defines the script language and the mapping file.
- [GRAMMAR.md](GRAMMAR.md) gives the exact shape of both files; `Language.java` is generated from it.
- [TELEOP-IDEAS.md](TELEOP-IDEAS.md) lists what the same package can do for TeleOp.
- [docs/CLASSES.md](docs/CLASSES.md) describes every package, class and interface, and how each
  relates to the design that was reviewed before the build.
- [docs/](docs) has the design diagrams: [data flow](docs/1-data-flow.svg),
  [classes of the language](docs/2a-classes-core.svg), classes of the runtime ([all packages](docs/2b-classes-all.svg), then one figure per way of
  running: [on MercurialFTC and Pedro Pathing](docs/2b-classes-mercurial-pedro.svg),
  [on Pedro Pathing alone](docs/2b-classes-pedro.svg), [on its own](docs/2b-classes-standalone.svg);
  each is cut out of the first so classes keep their place, and `docs/2b-classes.py` holds the one
  description they all come from),
  [sequence](docs/3-sequence.svg), [interaction](docs/4-interaction.svg).

## From a drawing to a moving robot

1. Draw the path in the Visualizer and export it. Name the file `something.pp.json`.
2. Put it in `TeamCode/src/main/assets/jitbrain/` and install the app, or copy it straight to
   `/sdcard/FIRST/jitbrain/` on the robot.
3. At app start the drawing becomes `something.yaml`: the `paths:` section is filled in and a
   `steps:` section follows every path in order.
4. Edit `steps:` by hand: add commands (`shoot-pollen`, `light: blue`) and say when each starts
   (`start-with`, `start-after`, `at-location`, `at-time`, `when`, `before`).
5. Restart the Robot Controller app once so the new script appears in the autonomous list.
   After that, an edited script takes effect at the next INIT.

Drawing the path again later replaces only `start:` and `paths:`; your steps are kept
(the previous file is saved as `something.yaml.bak`).

## The files on the robot

Everything is in `/sdcard/FIRST/jitbrain/`:

| File | What it is | Who edits it |
|---|---|---|
| `*.pp.json` | Visualizer drawings | the Visualizer |
| `*.yaml` | scripts, one autonomous entry each | you |
| `mapping.xml` | script command → Java method | whoever adds a mechanism |
| `robot.properties` | BIOBUZZ only: hardware names, positions, speeds, timings | you, while tuning |

The copies in `TeamCode/src/main/assets/jitbrain/` are the defaults that ship with the app. At
app start each one is copied to the robot **unless you changed the robot's copy**: an edited file
is never overwritten, and the newer app version is saved next to it as `name.from-app`.

To edit a file on the robot use Android Studio's Device Explorer, or
`adb pull /sdcard/FIRST/jitbrain/auto-path.yaml` and `adb push` it back.

## Modules

| Gradle module | Folder | Contains | Depends on |
|---|---|---|---|
| `:jitbrain-core` | `jitbrain/core` | language, converter, reader, engine (`PlanRun`), `Routine` API, emitter, path maths, command line | plain Java |
| `:jitbrain-pedro` | `jitbrain/pedro` | core paths → Pedro paths (`PedroPaths`); a drive on Pedro's `Follower` (`PedroDrive`) | Pedro Pathing |
| `:jitbrain-ftc` | `jitbrain/ftc` | files on the robot, plain-`LinearOpMode` runner (`FtcLoop`, `FtcScripts`) | FTC SDK |
| `:jitbrain-mercurial` | `jitbrain/mercurial` | runs scripts as MercurialFTC programs (`JitBrain`, `MercurialBackend`) | MercurialFTC |
| `:jitbrain-utils` | `jitbrain/utils` | reads `GRAMMAR.md` and generates core's `lang/Language.java`; a tool, not part of the robot app | plain Java |

The Java package is `io.github.wicrobotics.jitbrain`. It is only a name; rename it before publishing
the library if you prefer another.

An app uses the package by adding one line to `TeamCode/build.gradle`:

```groovy
implementation project(':jitbrain-mercurial')
```

## Command line

Run from the project folder; `gradlew` is `./gradlew` on macOS and Linux.

```
gradlew :jitbrain-core:jitbrain --args="convert drawing.pp.json -o script.yaml"
gradlew :jitbrain-core:jitbrain --args="check script.yaml mapping.xml"
gradlew :jitbrain-core:jitbrain --args="emit script.yaml mapping.xml --as mercurial-java -o TeamCode/src/main/java/..."
gradlew :jitbrain-core:jitbrain --args="schema mapping.xml -o jitbrain.schema.json"
```

- `check` finds the same mistakes the robot would find at INIT, on your laptop.
- After changing `GRAMMAR.md`, `gradlew :jitbrain-utils:generateLanguage` writes the new
  `Language.java`; `gradlew :jitbrain-utils:checkGrammar` only checks.
- `schema` writes a JSON Schema that makes editors (VS Code with the YAML extension) complete
  command names and underline mistakes while you type.

## Static code instead of a script

`emit` writes a script as a Java or Kotlin source file: `mercurial-java`, `mercurial-kotlin`,
`pedro-java` or `pedro-kotlin` (the last two need no Mercurial). The file reads nothing at INIT.
It uses the `Routine` API, which has one method per word of the language and runs on the same
engine as scripts, so it behaves exactly like the script it came from.
`TeamCode/.../WIC/AutoPathScript.java` is `auto-path.yaml` emitted this way.

The emitter cannot see your classes, so it assumes each device class is created from one argument
(the Mercurial `Context`, or the `HardwareMap`). A class built from other devices says so in the
mapping file: `<device id="midbrain" class="..." needs="intake elevator sorter shooter"/>`.

## Without Mercurial

Add `:jitbrain-ftc` instead of `:jitbrain-mercurial` and switch the scripts on from TeamCode:

```java
public class Scripts {
    @OpModeRegistrar
    public static void register(OpModeManager manager) {
        FtcScripts.register(manager);
    }
}
```

The drive in `mapping.xml` is then a small class of yours that extends `PedroDrive`, and a
mechanism with work to do on every loop implements `Periodic`. This path is tested on the desktop
only (see "What is tested").

## Staying independent of Mercurial and Pedro

- `:jitbrain-core` imports neither Mercurial, Pedro nor the FTC SDK. It talks to the outside
  through small interfaces: `DriveAdapter` (follow, hold, stop, pose, progress), `Clock`,
  `Backend`, `Periodic`, and `Localizer` / `DriveOutput` (reserved for a built-in follower).
- Path shape is plain maths in the core (`PathGeometry`), so a follower other than Pedro can use
  the same scripts.
- Dropping **Mercurial** is possible today: `:jitbrain-ftc`.
- Dropping **Pedro** needs one more piece that is not written: a follower that implements
  `DriveAdapter` from your own sensors (`Localizer`) and motors (`DriveOutput`). It would not drive
  as well as a tuned Pedro without real tuning work.

## The BIOBUZZ robot

`TeamCode/.../WIC/`: `Drivetrain`, `Intake`, `Elevator`, `Sorter`, `Shooter` (one class per
mechanism), `brain/Midbrain` (the game actions), `brain/Cortex` (TeleOp) and
`controlschemes/DefaultControlScheme` (which button does what). The layers follow the DECODE code.

**Written without the robot at hand. Check these before relying on them:**

1. **Hardware names** in `robot.properties` are guesses (`intake left`, `elevator left`, `sorter`, ...).
   Only `flywheel`, `rgbIndicator` and the drive names come from existing code. A wrong name shows a
   warning on the Driver Station that names the setting, and the mechanism runs without that part.
   Before a competition set `hardware.missing = stop`.
2. **What the game actions do.** All four are taken to work the same way: the sorter turns to
   pollen or nectar while the flywheels spin up, then the elevator goes up, pauses and comes down
   once per piece. "Drop" is the same with slow flywheels, or runs the intake backwards with
   `drop.via = intake`. If the robot works differently, `Midbrain.deliver` is the one method to change.
3. **Every number** (servo positions, RPM, seconds) is a placeholder to tune.
4. **Stick directions** in TeleOp: if one is reversed, make its `drive.*-scale` negative.
5. **The second flywheel motor** is not listed: add it to `shooter.motors`.

## What is tested

`gradlew :jitbrain-utils:test :jitbrain-core:test :jitbrain-pedro:test :jitbrain-ftc:testDebugUnitTest :jitbrain-mercurial:testDebugUnitTest :TeamCode:testDebugUnitTest`
runs 109 tests on a laptop, among them:

- the converter on real Visualizer files, and the reader's error messages;
- the grammar notation, the generator, and that `Language.java` matches `GRAMMAR.md`;
- the engine on a simulated robot with a pretend clock: every constraint, limit and block;
- scripts on the **real Mercurial scheduler**;
- paths compared point by point with the paths Pedro builds;
- `PedroDrive` on Pedro's real `Follower`;
- emitted Java **and Kotlin** handed to the real compilers (the Kotlin tests use Android Studio's
  compiler and are skipped where there is none);
- the BIOBUZZ mechanisms and game actions with pretend motors, and `mapping.xml` checked against
  the Java it names.

**Not tested: anything on a real robot.** In particular: that the scripts appear in the Driver
Station list, the first INIT (file copying, and how long reading takes on a Control Hub: about a
third of a second on a laptop for the first script, a few milliseconds after that), and of course
the driving and the mechanisms themselves.

## Differences from the reviewed plan

- **One engine, not one fiber per step.** A single Mercurial state machine moves every step on once
  per scheduler poll. Measured on MercurialFTC 2.0.1-beta1, a `waitUntil` fiber is only checked on
  every third poll, so the planned design would have reacted two to four loops late.
- **A command may still be written in Mercurial**: a method that returns a `Continuation.Builder`
  runs as its own fiber, and if it throws, only that step fails.
- `when` and `before` keep a step's place in the default order; `start-after`, `start-with`,
  `at-time` and `at-location` replace it.
- `if-late: run | skip` says what happens when `wait-at-most` runs out (the "late step runs anyway" option).
- Relative moves (`translate`, `rotate: by`) count from where the robot was *told* to be, so small
  errors do not add up; after a drive step is cut short they count from where it really is.
- Curves through points match Pedro's exactly.
- The emitter writes `Routine` code rather than raw Mercurial code, so script and emitted code
  cannot drift apart.
- `Drivetrain` now owns the localizer and implements `DriveAdapter`; `AutoPathMerc` was adjusted to it.
