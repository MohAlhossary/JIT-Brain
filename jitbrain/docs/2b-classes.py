import sys
out = sys.argv[1]
P = {
 'core': [
  ('Backend', ['<<interface>>', '+run(plan, mapping)'], 'core'),
  ('LoopBackend', [], 'core'),
  ('PlanRun', ['+begin()', '+tick()', '+isOver()', '+abort()'], 'core'),
  ('Clock', ['<<interface>>', '+seconds()'], 'core'),
  ('DriveAdapter', ['<<interface>>', '+follow(pathGeometry, holdEnd)', '+hold(pose)', '+stop()', '+pose()', '+progress()'], 'core'),
  ('Periodic', ['<<interface>>', '+update()'], 'core'),
  ('DeviceRegistry', [], 'core'),
  ('BuiltInFollower', ['not written yet'], 'later'),
  ('PathGeometry', ['+pointAt(progress)', '+headingAt(progress)', '+progressNear(point)'], 'core'),
  ('Localizer', ['<<interface>>'], 'core'),
  ('DriveOutput', ['<<interface>>'], 'core'),
  ('Routine', ['+follow(path)', '+command(name, mechanism)', '+build(drive, clock) PlanRun'], 'core'),
 ],
 'mercurial': [
  ('JitBrain', ['registers one program per script'], 'merc'),
  ('MercurialBackend', [], 'merc'),
  ('PlanProcess', ['ticks PlanRun on every scheduler poll'], 'merc'),
 ],
 'ftc': [
  ('FtcScripts', ['registers one OpMode per script'], 'ftc'),
  ('FtcLoop', ['+run(opMode, script)', '+run(opMode, routine, drive)'], 'ftc'),
 ],
 'pedro': [
  ('PedroPaths', ['+path(pathGeometry)'], 'pedro'),
  ('PedroDrive', [], 'pedro'),
 ],
 'TeamCode': [
  ('Drivetrain', [], 'team'),
  ('Midbrain', ['+shootPollen(count)', '+shootNectar(count)', '+dropPollen(count)', '+dropNectar(count)'], 'team'),
  ('Mechanisms', ['Intake, Elevator, Sorter, Shooter'], 'team'),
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
def make(name, packages):
    have = {c[0] for p in packages for c in P[p]}
    s = 'classDiagram\n  direction TB\n'
    for p in packages:
        s += '  namespace %s {\n' % p
        for cname, members, style in P[p]:
            s += '    class %s:::%s {\n' % (cname, style) + ''.join('      %s\n' % m for m in members) + '    }\n'
        s += '  }\n'
    s += '\n'
    for r in R:
        a, _, b = r.split(' : ')[0].split(' ')
        if a in have and b in have: s += '  ' + r + '\n'
    open('%s/2b-classes-%s.mmd' % (out, name), 'w', encoding='utf8', newline='\n').write(s + '\n' + STYLE)
make('all', ['mercurial', 'ftc', 'core', 'pedro', 'TeamCode'])
make('mercurial', ['core', 'mercurial'])
make('pedro', ['core', 'pedro'])
make('teamcode', ['core', 'TeamCode'])
