# Tasks: readme-visual-examples

## Task 01-doc-infrastructure-autostretch

Establishes the `AstroProcessDocTest` class end-to-end: the `docs/images/` output directory, the 100×100 linear baseline, the `writeDocImagePair` helper with structural assertions, and the first complete working documentation pair — `autoStretch` before/after images plus their README link. All subsequent tasks build on this scaffold.

### Implementation steps

- [x] Create `AstroProcessDocTest` in the `astro/process` test package, inheriting from `AbstractAstroProcessIntegrationTest`
- [x] Add `@BeforeAll` setup that creates `docs/images/` (relative to the project root) if it does not already exist
- [x] Implement `createLinearBaseline()`: a 100×100 synthetic image via `createRandomAstroImage` with dark sky (background ≈ 0.10), no stretch applied
- [x] Implement `writeDocImagePair(stepName: String, before: Image, after: Image)`: writes `docs/images/enhance_<stepName>_before.png` and `docs/images/enhance_<stepName>_after.png` using `ImageWriter`, then asserts (1) both files exist, (2) both images read back as 100×100, and (3) at least one pixel value differs between before and after
- [x] Add `docAutoStretch` test method: call `createLinearBaseline()`, apply `stretchAutoSTF` with default parameters, call `writeDocImagePair("autostretch", before, after)`
- [x] Add the Markdown image line `![before](docs/images/enhance_autostretch_before.png) → ![after](docs/images/enhance_autostretch_after.png)` immediately beneath the `autoStretch` step description in the `### Available Enhancement Step Types` section of `README.md`

### Acceptance criteria

- [x] `./gradlew test --tests "*.AstroProcessDocTest.docAutoStretch"` produces `docs/images/enhance_autostretch_before.png` and `docs/images/enhance_autostretch_after.png`
- [x] Both output PNGs are exactly 100×100 pixels (verified by reading back with `ImageReader`)
- [x] The before and after PNGs have at least one differing pixel
- [x] `README.md` `autoStretch` entry in `### Available Enhancement Step Types` contains the image reference line
- [x] Test passes when `docs/images/` does not pre-exist (directory is created automatically)
- [x] Running the test a second time overwrites the PNGs without error (no reference-image lock-in)

### Quality gates

- [x] `./gradlew build` compiles with no new warnings
- [x] `./gradlew test` passes with no regressions in pre-existing tests

---

## Task 02-linear-stretch-docs

Adds before/after documentation pairs for the three remaining linear-baseline stretch steps — `linearPercentile`, `arcsinh`, and `generalizedHyperbolicStretch` — reusing the `createLinearBaseline()` helper and `writeDocImagePair` from task 01.

**Depends on:** 01-doc-infrastructure-autostretch

### Implementation steps

- [x] Add `docLinearPercentile` test: call `createLinearBaseline()`, apply `stretchLinearPercentile` with default parameters, call `writeDocImagePair("linearpercentile", ...)`
- [x] Add `docArcsinh` test: call `createLinearBaseline()`, apply `stretchAsinh` with default parameters, call `writeDocImagePair("arcsinh", ...)`
- [x] Add `docGeneralizedHyperbolicStretch` test: call `createLinearBaseline()`, apply `stretchGHS` with default parameters, call `writeDocImagePair("generalizedhyperbolicstretch", ...)`
- [x] Add README image lines immediately beneath the `linearPercentile`, `arcsinh`, and `generalizedHyperbolicStretch` step descriptions in `### Available Enhancement Step Types`

### Acceptance criteria

- [x] Running the three test methods produces exactly 6 files in `docs/images/`: `enhance_linearpercentile_before.png`, `enhance_linearpercentile_after.png`, `enhance_arcsinh_before.png`, `enhance_arcsinh_after.png`, `enhance_generalizedhyperbolicstretch_before.png`, `enhance_generalizedhyperbolicstretch_after.png`
- [x] All 6 files are 100×100 pixels
- [x] Each after file has at least one pixel that differs from its corresponding before file
- [x] `README.md` contains image reference lines for the `linearPercentile`, `arcsinh`, and `generalizedHyperbolicStretch` step entries

### Quality gates

- [x] `./gradlew build` compiles with no new warnings
- [x] `./gradlew test` passes with no regressions

---

## Task 03-stretched-baseline-docs

Adds a `createStretchedBaseline()` helper (linear baseline with `stretchAutoSTF` applied, matching typical post-stretch state) and generates before/after documentation pairs for `sigmoid`, `reduceNoise`, and `tgvDenoise`.

**Depends on:** 01-doc-infrastructure-autostretch

### Implementation steps

- [x] Implement `createStretchedBaseline()`: call `createLinearBaseline()` then apply `stretchAutoSTF` with default parameters; write the result to `docs/images/enhance_stretched_baseline.png`; return the image
- [x] Add `docSigmoid` test: call `createStretchedBaseline()`, apply `stretchSigmoidLike` with default parameters, call `writeDocAfterImage("sigmoid", ...)`
- [x] Add `docReduceNoise` test: call `createStretchedBaseline()`, apply `reduceNoiseUsingMultiScaleMedianTransformOverAllChannels` with default parameters, call `writeDocAfterImage("reducenoise", ...)`
- [x] Add `docTgvDenoise` test: call `createStretchedBaseline()`, apply `tgvDenoise` with default parameters, call `writeDocAfterImage("tgvdenoise", ...)`
- [x] Add README image lines immediately beneath the `sigmoid`, `reduceNoise`, and `tgvDenoise` step descriptions in `### Available Enhancement Step Types`, using `enhance_stretched_baseline.png` as the before image

### Acceptance criteria

- [x] Running the three test methods produces `docs/images/enhance_stretched_baseline.png` plus 3 after files: `enhance_sigmoid_after.png`, `enhance_reducenoise_after.png`, `enhance_tgvdenoise_after.png`
- [x] All 4 files are 100×100 pixels
- [x] Each after file has at least one pixel that differs from the stretched baseline
- [x] `README.md` contains image reference lines for the `sigmoid`, `reduceNoise`, and `tgvDenoise` step entries, with `enhance_stretched_baseline.png` as the before image

### Quality gates

- [x] `./gradlew build` compiles with no new warnings
- [x] `./gradlew test` passes with no regressions

---

## Task 04-remove-background-docs

Adds a `createGradientBaseline()` helper (linear baseline with a programmatic intensity ramp) and generates the `removeBackground` before/after documentation pair showing gradient removal.

**Depends on:** 01-doc-infrastructure-autostretch

### Implementation steps

- [ ] Implement `createGradientBaseline()`: take `createLinearBaseline()` and add a smooth, channel-varying linear spatial ramp (e.g., channel R ramps left-to-right 0→0.25, channel G ramps top-to-bottom 0→0.25, channel B diagonally 0→0.25), blended additively and clipped to [0.0, 1.0]
- [ ] Add `docRemoveBackground` test: use `createGradientBaseline()` as before; call the background-estimation and subtraction functions from `astro.background.Interpolate` to produce the after image; write before to `enhance_removebackground_before.png` and after to `enhance_removebackground_after.png` using `ImageWriter`, assert both files exist, are 100×100, and differ (the gradient baseline is unique to this step so it gets its own before file)
- [ ] Add README image line immediately beneath the `removeBackground` step description in `### Available Enhancement Step Types`

### Acceptance criteria

- [ ] Running `docRemoveBackground` produces `docs/images/enhance_removebackground_before.png` and `docs/images/enhance_removebackground_after.png`
- [ ] Both files are 100×100 pixels
- [ ] The after image has at least one pixel that differs from the before image
- [ ] `README.md` contains the image reference line for the `removeBackground` step entry

### Quality gates

- [ ] `./gradlew build` compiles with no new warnings
- [ ] `./gradlew test` passes with no regressions

---

## Task 05-star-separation-docs

Generates before/after documentation pairs for `extractStars` and `removeStars` by running a minimal `AstroProcess` instance (calibration and alignment disabled, single enhance step configured) with the stretched baseline injected as the sole light frame, mirroring how `AstroProcessIntegrationTest` exercises the pipeline.

**Depends on:** 01-doc-infrastructure-autostretch

### Implementation steps

- [ ] Add `docExtractStars` test: call `createStretchedBaseline()` to get the before image; configure a minimal `ProcessConfig` with calibration and alignment disabled and a single `extractStars` enhance step; run `AstroProcess` with the stretched baseline as the only light frame; save the pipeline output as "after"; call `writeDocAfterImage("extractstars", ...)`
- [ ] Add `docRemoveStars` test: same setup with a `removeStars` enhance step; save the pipeline output as "after"; call `writeDocAfterImage("removestars", ...)`
- [ ] Add README image lines immediately beneath the `extractStars` and `removeStars` step descriptions, using `enhance_stretched_baseline.png` as the before image

### Acceptance criteria

- [ ] Running both test methods produces `enhance_extractstars_after.png` and `enhance_removestars_after.png` in `docs/images/`
- [ ] Both after files are 100×100 pixels
- [ ] Each after file has at least one pixel that differs from the stretched baseline
- [ ] `README.md` contains image reference lines for `extractStars` and `removeStars`, with `enhance_stretched_baseline.png` as the before image
- [ ] Neither test triggers calibration or alignment processing (config has those stages disabled)

### Quality gates

- [ ] `./gradlew build` compiles with no new warnings
- [ ] `./gradlew test` passes with no regressions

---

## Task 06-high-dynamic-range-docs

Generates the `highDynamicRange` before/after documentation pair by constructing three tone-mapped variants of the linear baseline and combining them via `highDynamicRange(imageSuppliers)`.

**Depends on:** 01-doc-infrastructure-autostretch

### Implementation steps

- [ ] Call `createStretchedBaseline()` (writes `enhance_stretched_baseline.png`) to get the auto-stretched variant; apply `stretchSigmoidLike` to produce the sigmoid variant; call `createLinearBaseline()` for the raw linear variant
- [ ] Call `highDynamicRange(listOf({ linear }, { stretched }, { sigmoid }))` to produce the combined output
- [ ] Use the stretched baseline as "before" and the HDR result as "after"; call `writeDocAfterImage("highdynamicrange", ...)`
- [ ] Add README image line immediately beneath the `highDynamicRange` step description, using `enhance_stretched_baseline.png` as the before image

### Acceptance criteria

- [ ] Running `docHighDynamicRange` produces `docs/images/enhance_highdynamicrange_after.png`
- [ ] The after file is 100×100 pixels
- [ ] The after file has at least one pixel that differs from the stretched baseline
- [ ] `README.md` contains the image reference line for the `highDynamicRange` step entry, with `enhance_stretched_baseline.png` as the before image

### Quality gates

- [ ] `./gradlew build` compiles with no new warnings
- [ ] `./gradlew test` passes with no regressions
