# Tasks: rcd-debayer

## Task [01-rcd-algorithm-core]

Add `RCD` to the `DebayerInterpolation` enum and implement the full RCD algorithm end-to-end: from the enum entry through the `when (interpolation)` dispatch, out to verified output images in the test suite. The algorithm interpolates color ratios R/G and B/G using horizontal and vertical gradient estimates from the mosaic; a fixed internal epsilon (~1e-5) prevents division-by-zero when Green ≈ 0. Output is a full-resolution 3-channel RGB `MatrixImage` — same contract as all other full-resolution algorithms. The existing reference-image test loop (`BayerPattern.entries × DebayerInterpolation.entries`) auto-inherits `RCD` and generates four new reference PNGs on first run; those must be committed.

Note: `Image.debayerCleanupBadPixels()` has its own default `interpolation = Bilinear` that is separate from `DebayerConfig`. That default is intentionally left at `Bilinear` per the PRD scope — only the pipeline config default changes (in Task 03).

### Implementation steps

- [x] Add `RCD` to the `DebayerInterpolation` enum
- [x] Implement the RCD algorithm branch in the `when (interpolation)` dispatch in `Debayer.kt`, cross-referencing the LibRaw/RawTherapee reference implementation
- [x] Run `./gradlew test --tests "*.ImageDebayerTest"` to generate the four new `${BayerPattern}_RCD` reference PNGs
- [x] Visually inspect the four generated reference PNGs for reasonable color output (no solid-color frames, no obvious corruption)
- [x] Commit the four new reference PNG files alongside the code change

### Acceptance criteria

- [x] `DebayerInterpolation.RCD` compiles and appears in `DebayerInterpolation.entries`
- [x] `Image.debayer(bayerPattern, DebayerInterpolation.RCD)` returns a `MatrixImage` with `channels == [Red, Green, Blue]` and the same width × height as the input
- [x] All four `${BayerPattern}_RCD` reference PNGs are committed; re-running the test on a clean checkout verifies pixel-for-pixel identity
- [x] `debayer(red = 2.0)` produces a Red channel mean strictly greater than `debayer(red = 1.0)` with RCD (gain multiplier is applied to the correct channel)
- [x] `debayer(blue = 2.0)` produces a Blue channel mean strictly greater than `debayer(blue = 1.0)` with RCD
- [x] YAML value `interpolation: "RCD"` deserializes to `DebayerInterpolation.RCD` without error

### Quality gates

- [x] `./gradlew build` produces zero new compiler warnings
- [x] All pre-existing tests continue to pass

---

## Task [02-rcd-narrowband-stability]

*Depends on: 01-rcd-algorithm-core*

Add a dedicated test that exercises RCD's core stability property: synthesise a Bayer mosaic where all Green cells are exactly `0.0` and Red/Blue cells carry non-trivial signal (e.g. a horizontal gradient from ~0.2 to ~0.8). Debayer with `DebayerInterpolation.RCD` and assert that the algorithm is numerically stable and propagates signal correctly. Commit the reference image to lock the output.

### Implementation steps

- [x] Construct a synthetic Bayer mosaic `MatrixImage` in RGGB layout with Green cells = 0.0 and Red/Blue cells = a non-trivial value (e.g. horizontal gradient ~0.2–0.8)
- [x] Debayer the synthetic mosaic with `DebayerInterpolation.RCD`
- [x] Assert numeric stability: no NaN, no Infinity (check raw output values before any clamping is applied)
- [x] Assert signal propagation: Red channel mean and Blue channel mean each exceed `0.1` (proportional to input signal level)
- [x] Call `assertReferenceImage` to commit and lock the output

### Acceptance criteria

- [x] Test method exists in `ImageDebayerTest` (or a dedicated `ImageRcdDebayerTest` if needed for size)
- [x] RCD produces no NaN or Infinity values in any output channel when all Green cells in the input are `0.0`
- [x] All output pixel values are in `[0.0, 1.0]` without needing any explicit clamping applied by the test (the algorithm or the `debayer` function must ensure this natively)
- [x] Red channel mean > `0.1` and Blue channel mean > `0.1`, demonstrating ratio-based interpolation propagated the non-zero signal
- [x] Reference PNG is committed; re-running the test on a clean checkout verifies pixel-for-pixel identity

### Quality gates

- [x] `./gradlew test --tests "*.ImageDebayerTest"` passes (or `*.ImageRcdDebayerTest` if split)
- [x] No new compiler warnings

---

## Task [03-rcd-default]

*Depends on: 01-rcd-algorithm-core*

Change the default value of `interpolation` in `DebayerConfig` from `AMaZE` to `RCD`. Two integration tests use `DebayerConfig(enabled = true, bayerPattern = BayerPattern.RGGB, cleanupBadPixels = false)` without an explicit `interpolation` — their reference images were generated with `AMaZE` and will be invalidated by this change. Delete those reference images, regenerate them with the RCD output, visually verify the regenerated images, and commit them.

### Implementation steps

- [x] Change the `DebayerConfig.interpolation` default from `AMaZE` to `RCD`
- [x] Identify integration tests that construct `DebayerConfig` without an explicit `interpolation` (currently: `processAstro runs with bayered light frames` and `processAstro runs with bayered light frames and calibration frames`)
- [x] Delete the reference images for those two tests under `test-results/`
- [x] Run `./gradlew test --tests "*.AstroProcessIntegrationTest"` to regenerate those reference images
- [x] Visually inspect the regenerated reference PNGs to confirm they look correct (reasonable color, no corruption)
- [x] Commit the updated reference images alongside the default change

### Acceptance criteria

- [x] `DebayerConfig().interpolation == DebayerInterpolation.RCD`
- [x] A `kimage-astro-process.yaml` `debayer` block without an `interpolation` key deserializes to `DebayerInterpolation.RCD`
- [x] A `kimage-astro-process.yaml` `debayer` block with `interpolation: "AMaZE"` still deserializes to `DebayerInterpolation.AMaZE`
- [x] All tests pass (including the two integration tests whose reference images were regenerated)
- [x] No integration test constructs `DebayerConfig(interpolation = DebayerInterpolation.AMaZE)` where it actually intended to rely on the default

### Quality gates

- [x] `./gradlew build` produces zero new compiler warnings
- [x] `./gradlew test` passes with no skips or failures

---

## Task [04-rcd-readme]

*Depends on: 01-rcd-algorithm-core, 03-rcd-default*

Update `README.md` to document `RCD` fully. The algorithm list appears in four locations: inline comments in the format stage block, calibration stage block, and enhance step block, plus a prose algorithm-description section. All four must be updated. The YAML example snippets that show `interpolation: "AHD"` should be updated to `interpolation: "RCD"` to match the new default. Any prose that calls AMaZE the recommended or default algorithm must be updated.

### Implementation steps

- [x] Add `RCD` to the inline algorithm list in the format stage YAML reference
- [x] Add `RCD` to the inline algorithm list in the calibration stage YAML reference
- [x] Add `RCD` to the inline algorithm list in the enhance step YAML reference
- [x] Add an `RCD` entry in the algorithm description section (alongside the existing entries for AHD, GLI, VNG, PPG, AMaZE) explaining ratio-based interpolation and the narrowband advantage
- [x] Update YAML example snippets that show `interpolation: "AHD"` (or another non-default algorithm) to reflect `RCD` as the recommended algorithm
- [x] Find and update any sentence that calls AMaZE the recommended, default, or highest-quality algorithm

### Acceptance criteria

- [x] README lists `RCD` in all four locations where the algorithm list appears (format stage, calibration stage, enhance step inline, algorithm description section)
- [x] The algorithm description section contains at least one sentence explaining that RCD interpolates color ratios (R/G, B/G) and is particularly stable for narrowband frames with near-zero Green signal
- [x] No sentence in README calls AMaZE the recommended, default, or highest-quality algorithm without qualification
- [x] YAML example snippets in README are consistent with `RCD` as the new default
- [x] `./gradlew build` passes

### Quality gates

- [x] `./gradlew build` passes with no errors
- [x] README changes are internally consistent (described default matches `DebayerConfig` default from Task 03)
