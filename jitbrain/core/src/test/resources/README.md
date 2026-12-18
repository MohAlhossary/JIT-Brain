# Test files

- `blue-sample.pp.json`: a real export from the Pedro Pathing Visualizer (format 2.0.0). It is the
  drawing that the hand-written `AutoPathMerc` was made from, so the converter's output can be
  compared with known-good numbers.
- `visualizer-features.pp.json`: from the Pedro Pathing Visualizer's own test suite
  (`test/golden/features-1.5/normalized.json`, Apache License 2.0,
  https://github.com/Pedro-Pathing/Visualizer). It covers a group, a through-curve, a piecewise
  heading with a linked piece, and waits.
- `example.yaml`: the complete example from `LANGUAGE.md`.
- `mapping.xml`: a small mapping file used by the reader tests.
