# TeleOp ideas for JIT Brain

JIT Brain was built for autonomous, but its engine does not know which period it is in. It takes
a list of steps, each with conditions for starting and limits for waiting and running, and moves
them on once per loop. TeleOp has the same needs whenever one button should do several things.

Each idea says **why this package helps** and **what it still needs**.

## Already in the code

**1. One button, one game action.**
`shoot-pollen` and the other three actions are short sequences (sort, spin up, lift, lower) written
with the `Routine` API. TeleOp starts one from a button (`Midbrain.deliver`), autonomous from a script.
- Why: the sequence, its timeouts and its cancel behaviour are written once and tested once, and
  the driver gets exactly what autonomous does. A second button press replaces the running action
  cleanly instead of fighting it.
- Needs: nothing.

**2. Tuning without rebuilding.**
Speeds, positions and timings are in `robot.properties`, read at every INIT.
- Why: a drive-practice session can try ten flywheel speeds without a laptop build in between.
- Needs: nothing.

**3. Hand-over from autonomous.**
`then: TeleOp` in a script selects the TeleOp program when autonomous ends.
- Why: no fumbling on the Driver Station between periods.
- Needs: nothing. Passing the final pose on to TeleOp would be a small addition (see 6).

## Small additions

**4. Macros in a file.**
Bind a button to a script, for example `macros/cycle.yaml`: intake on, wait for a piece, spin up,
shoot. Pressing starts it; pressing again, or any other macro, stops it.
- Why: the drive team can change a macro in the pit by editing text. Everything a macro needs is
  already in the language: order, "at the same time", conditions, `run-at-most`, cancel.
- Needs: a `MacroRunner` that reads the file at INIT and ticks a `PlanRun` per press (about a
  page of code; `Midbrain.deliver` already does this for built-in actions), and a rule that a
  macro's drive steps give way to the sticks.

**5. Gamepad layout in a file.**
A section such as `buttons: {a: shoot-pollen, right-bumper: "intake: in"}` in place of
`DefaultControlScheme`.
- Why: `mapping.xml` already turns names into checked method calls, so a button table is only a
  second way of triggering them. Left-handed and right-handed layouts, or one per driver, become
  files instead of classes.
- Needs: a small reader for the table and a loop that watches the buttons.

**6. Drive assists.**
A button that drives to the shooting spot or turns to face the goal (`go-to`, `rotate`), giving
control back the moment the driver moves a stick.
- Why: paths and points from the Visualizer are reusable in TeleOp, and "newer command takes
  over the drive" is already how the engine behaves.
- Needs: the pose carried over from autonomous, and stick movement treated as a command that
  takes over.

**7. Things that happen by position.**
"Spin the flywheels up when the robot enters the shooting zone", "light turns green in range".
- Why: `at-location` and `when` are evaluated every loop anyway; a step that waits for a place does
  not care who is driving.
- Needs: a way to re-arm a step so it can fire again each time the robot comes back.

**8. Things that happen by time.**
`at-time: 100s` to flash the light or rumble the gamepad for endgame, or to lower a mechanism
before the final buzzer.
- Why: `at-time` exists; TeleOp just has a longer clock.
- Needs: a rumble command in the mapping file.

**9. Driver feedback from conditions.**
Light blue while spinning up, green when `shooter-ready`, red when `jammed`.
- Why: conditions are already named in `mapping.xml`; showing them is a table of condition → colour.
- Needs: a small loop that sets the light from the first true condition.

**10. Interlocks.**
"No shooting while the elevator is moving", "no intake while jammed".
- Why: `when: not jammed` with `wait-at-most` and `if-late: skip` is an interlock already, and a
  command that throws fails only its own step instead of stopping the OpMode.
- Needs: nothing for macros (idea 4); for raw buttons, the layout file (idea 5) would carry a
  `when` per button.

## Larger

**11. Pit check.**
A script that runs every mechanism in turn and logs what it sees: intake in, intake out, elevator
up and down, each sorter position, flywheels to speed within two seconds.
- Why: it is an ordinary script; non-programmers can extend it, and a step that fails or is cut
  short is reported by name.
- Needs: only the script. Worth writing once the hardware names are settled.

**12. Record a drive, get a script.**
Log each TeleOp command with its time and the robot's pose, then write it out as a script with
`at-time` or `at-location` steps: a first draft of an autonomous made by driving it.
- Why: the script format is plain text meant for hand editing, so a rough recording is a useful
  starting point rather than an opaque replay file.
- Needs: a recorder in the control scheme and a writer for the script; the driving itself would be
  recorded as `go-to` points, which need thinning out.
