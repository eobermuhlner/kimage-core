# Tasks: Narrowband Alignment Pre-Stretch

## Task 01-dark-image-regression-test

Write a unit test that documents the dark-image star-detection failure mode and its fix via STF auto-stretch. The test creates a synthetic grayscale image (10×20 pixels) with a near-zero background (all zeros) and a single star-like peak at brightness 0.05 — well below the 0.2 default detection threshold. It first asserts that `findStars` on the raw image detects zero stars (the failure mode), then asserts that `findStars` on the auto-stretched version detects exactly one star at the correct position (the correct composition). This test acts as a regression guard: if the pre-stretch is ever accidentally removed from the pipeline call sites, this test documents the exact composition that must hold.

### Implementation steps

- [x] In the existing `FindStarsTest` class, add a test named `findStars detects faint star in dark image after auto-stretch`
- [x] Build a 10×20 `DoubleMatrix` with all values 0.0, set one interior pixel to 0.05 (e.g. row=10, col=5)
- [x] Wrap it in a single-channel `MatrixImage` (Channel.Gray)
- [x] Assert `findStars(image)` with default threshold returns exactly 0 stars
- [x] Apply `stretchAutoSTF()` with default parameters to produce a stretched image
- [x] Assert `findStars(stretchedImage)` returns exactly 1 star
- [x] Assert the returned star's x and y are within 0.5 pixels of the peak location
- [x] Run `./gradlew test --tests "*.FindStarsTest"` and confirm all tests pass

### Acceptance criteria

- [x] `findStars` called directly on the dark image (star brightness 0.05) returns exactly 0 stars
- [x] `findStars` called on the auto-stretched dark image returns exactly 1 star
- [x] The detected star's position is within 0.5 pixels of the pixel where the 0.05 peak was placed
- [x] All three pre-existing tests in `FindStarsTest` continue to pass

### Quality gates

- [x] No compiler warnings introduced
- [x] No new imports required beyond those already present in `FindStarsTest` (`stretchAutoSTF` is already accessible via the existing `ch.obermuhlner.kimage.astro.color.*` import pattern in the test package)

---

## Task 02-pipeline-prestretch-wiring

Wire the STF pre-stretch into every star-detection call site in the pipeline orchestrator. Add a single private helper function that applies `stretchAutoSTF` with default parameters (`shadowClipping=2.8`, `targetBackground=0.1`, `perChannel=false`) and returns the stretched image. Replace the raw image argument with the helper's output at exactly four call sites: the alignment stage reference-image star search, the per-frame alignment star search, the `imageAnalysis` function (backing the `stars` CLI command), and the `loadOrFindStars` function (used by the `removeStars` enhance step). The `findStars` function in `AlignStars.kt` and the `AlignConfig` data class must not be modified.

Note: `processExtractStars` contains a fifth `findStars` call but is intentionally excluded — it is an enhance step that runs on already-stretched stacked images, has its own per-step `starThreshold` in `ExtractStarsConfig`, and accepts a caller-specified channel. Pre-stretching there is a separate concern.

### Implementation steps

- [x] Add a private helper function `prepareImageForStarFinding(image: Image): Image` in `AstroProcess.kt` that returns `image.stretchAutoSTF()` with default parameters
- [x] In the alignment stage, replace the raw image passed to `findStars` for the reference light frame with `prepareImageForStarFinding(referenceLight)`
- [x] In the alignment stage, replace the raw image passed to `findStars` for each subsequent light frame with `prepareImageForStarFinding(light)`
- [x] In `imageAnalysis()`, replace the raw image passed to `findStars` with `prepareImageForStarFinding(image)`
- [x] In `loadOrFindStars()`, replace the raw image passed to `findStars` with `prepareImageForStarFinding(image)`
- [x] Run `./gradlew test` and confirm no regressions

### Acceptance criteria

- [x] Exactly 4 call sites in `AstroProcess.kt` are updated; `processExtractStars` is not modified
- [x] `findStars` in `AlignStars.kt` is unchanged — no new parameters, no body changes
- [x] `AlignConfig` data class is unchanged — no new fields
- [x] The private helper appears exactly once in `AstroProcess.kt`; no call site inlines `stretchAutoSTF` directly
- [x] All pre-existing tests in `AstroProcessIntegrationTest` pass
- [x] All tests in `FindStarsTest` (including the test added in Task 01) pass
- [x] Full test suite passes: `./gradlew test`

### Quality gates

- [x] No compiler warnings introduced
- [x] No new public API surface added (helper is `private`)
- [x] No new fields added to any `*Config` data class

---

## Task 03-readme-align-narrowband-note

Add a single explanatory sentence to the `align` configuration section of `README.md` next to the `starThreshold` parameter. The sentence explains that images are automatically pre-stretched before star detection, so narrowband users do not need to lower `starThreshold` manually.

### Implementation steps

- [x] Locate the `starThreshold` entry in the `align` config section of `README.md`
- [x] Add a note (as a comment on the YAML line, consistent with surrounding README style) stating that star detection applies automatic pre-stretching so narrowband images align correctly without adjusting this value
- [x] Confirm no other sections of `README.md` are modified

### Acceptance criteria

- [x] The `align` config section of `README.md` contains the word "narrowband"
- [x] The note appears adjacent to or within the `starThreshold` description
- [x] The note states that `starThreshold` does not need to be lowered for narrowband images
- [x] No other sections of `README.md` are changed

### Quality gates

- [x] Markdown renders without broken formatting (no unclosed fences, no broken YAML alignment)
