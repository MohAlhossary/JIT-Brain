"""Writes the Mermaid sources of the runtime class diagrams (2b-classes-*.mmd).

One description of classes and arrows gives five figures: every package together, and one per
scenario (the core with mercurial, ftc, pedro or TeamCode). A core class is left out of a scenario
it has nothing to do with. A class stays directly in the core only when at least two scenarios
use it; the others sit in sub-packages (geometry and routine are real Java packages, loop and
standalone are groupings made for these figures: their classes live in the runtime package). The SVG and PNG of each scenario are cut out of the picture of the
collective figure, so that every class stays where it is in the collective figure.

Usage: python 2b-classes.py <output folder> [pedro-first|teamcode-first]
"""
import sys

ALL = ('mercurial', 'ftc', 'pedro', 'teamcode')
# package -> (class, members, colour, scenarios that show it)
P = {
 'mercurial': [
  ('JitBrain', ['registers one program per script'], 'merc', ('mercurial',)),
  ('MercurialBackend', [], 'merc', ('mercurial',)),
  ('PlanProcess', ['ticks PlanRun on every scheduler poll'], 'merc', ('mercurial',)),
 ],
 'ftc': [
  ('FtcScripts', ['registers one OpMode per script'], 'ftc', ('ftc',)),
  ('FtcLoop', ['+run(opMode, script)', '+run(opMode, routine, drive)'], 'ftc', ('ftc',)),
 ],
 'core': [
  ('Backend', ['<<interface>>', '+run(plan, mapping)'], 'core', ('mercurial', 'ftc')),
  ('PlanRun', ['+begin()', '+tick()', '+isOver()', '+abort()'], 'core', ALL),
  ('Clock', ['<<interface>>', '+seconds()'], 'core', ALL),
  ('DriveAdapter', ['<<interface>>', '+follow(pathGeometry, holdEnd)', '+hold(pose)', '+stop()', '+pose()', '+progress()'], 'core', ALL),
  ('DeviceRegistry', [], 'core', ('mercurial', 'ftc', 'teamcode')),
  ('Periodic', ['<<interface>>', '+update()'], 'core', ('ftc', 'pedro')),
 ],
 'core.loop': [
  ('LoopBackend', [], 'core', ('ftc',)),
 ],
 'core.geometry': [
  ('PathGeometry', ['+pointAt(progress)', '+headingAt(progress)', '+progressNear(point)'], 'core', ('pedro',)),
 ],
 'core.routine': [
  ('Routine', ['+follow(path)', '+command(name, mechanism)', '+build(drive, clock) PlanRun'], 'core', ('teamcode',)),
 ],
 'core.standalone': [
  ('BuiltInFollower', ['not written yet'], 'later', ()),
  ('Localizer', ['<<interface>>'], 'core', ()),
  ('DriveOutput', ['<<interface>>'], 'core', ()),
 ],
 'pedro': [
  ('PedroDrive', [], 'pedro', ('pedro',)),
  ('PedroPaths', ['+path(pathGeometry)'], 'pedro', ('pedro',)),
 ],
 'TeamCode': [
  ('Drivetrain', [], 'team', ('teamcode',)),
  ('Midbrain', ['+shootPollen(count)', '+shootNectar(count)', '+dropPollen(count)', '+dropNectar(count)'], 'team', ('teamcode',)),
  ('Mechanisms', ['Intake, Elevator, Sorter, Shooter'], 'team', ('teamcode',)),
 ],
}
R = [
 'JitBrain --> MercurialBackend : runs', 'FtcScripts --> FtcLoop : runs',
 'Backend <|.. MercurialBackend', 'Backend <|.. LoopBackend', 'FtcLoop --> LoopBackend',
 'MercurialBackend --> PlanProcess', 'PlanProcess --> PlanRun', 'LoopBackend --> PlanRun',
 'LoopBackend --> Periodic : updates', 'PlanRun <-- Routine : builds', 'PlanRun --> Clock',
 'PlanRun --> DriveAdapter', 'PlanRun --> DeviceRegistry', 'DriveAdapter ..> PathGeometry',
 'DriveAdapter <|.. Drivetrain', 'DriveAdapter <|.. PedroDrive', 'DriveAdapter <|.. BuiltInFollower',
 'Periodic <|.. PedroDrive', 'Drivetrain --> PedroPaths', 'PedroDrive --> PedroPaths',
 'PathGeometry <.. PedroPaths', 'BuiltInFollower --> Localizer', 'BuiltInFollower --> DriveOutput',
 'DeviceRegistry ..> Midbrain : creates from XML', 'Midbrain --> Mechanisms', 'Midbrain --> Routine : game actions',
]
STYLE = '''  classDef core fill:#eeeeee,stroke:#666666,color:#111111
  classDef merc fill:#dbe8ff,stroke:#3f6fcf,color:#111111
  classDef ftc fill:#ebe1fb,stroke:#7a4fc2,color:#111111
  classDef pedro fill:#ffe9c7,stroke:#c07a12,color:#111111
  classDef team fill:#dff3e2,stroke:#2e8b45,color:#111111
  classDef later fill:#fde4ec,stroke:#c2457a,color:#111111,stroke-dasharray:6 4
'''
ORDER = {'pedro-first': ['mercurial', 'ftc', 'core', 'core.loop', 'core.geometry', 'core.routine', 'core.standalone', 'pedro', 'TeamCode'],
         'teamcode-first': ['mercurial', 'ftc', 'core', 'core.loop', 'core.geometry', 'core.routine', 'core.standalone', 'TeamCode', 'pedro']}

def classes(view):
    """package -> the classes a view shows; view None is the collective figure."""
    return {p: [c[0] for c in P[p] if view is None or view in c[3]] for p in P}

def source(view, order):
    shown = classes(view)
    have = {c for p in shown for c in shown[p]}
    s = 'classDiagram\n  direction TB\n'
    for p in order:
        if not shown[p]: continue
        s += '  namespace %s {\n' % p
        for name, members, style, _ in P[p]:
            if name in have:
                s += '    class %s:::%s {\n' % (name, style) + ''.join('      %s\n' % m for m in members) + '    }\n'
        s += '  }\n'
    s += '\n'
    for r in R:
        a, _, b = r.split(' : ')[0].split(' ')
        if a in have and b in have: s += '  ' + r + '\n'
    return s + '\n' + STYLE

if __name__ == '__main__':
    out = sys.argv[1]
    order = ORDER[sys.argv[2] if len(sys.argv) > 2 else 'pedro-first']
    for view in (None,) + ALL:
        open('%s/2b-classes-%s.mmd' % (out, view or 'all'), 'w', encoding='utf8', newline='\n').write(source(view, order))
