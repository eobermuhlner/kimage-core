# Tasks: align-autostretch-preview

## Task 01-align-preview-tests

Add `autoStretchPreview: AutoStretchPreviewConfig` to `AlignConfig` and write two failing integration tests (mono-enabled and OSC-enabled) that describe the expected behaviour. Both tests fail at this stage because no preview-generation code exists yet.

Note: The "disabled" negative test is deferred to Task 02 because asserting zero preview files trivially passes before any generation code exists — it only has meaning once the feature can be turned on.

Note: The new tests must inspect the aligned output directory directly (listing `_preview.jpg` files, reading them, checking channel count). The existing `assertAstroProcess` helper resolves files from the stack output — do not attempt to wedge aligned-directory checks into it. Write standalone file-system assertions for the aligned directory.

### Implementation steps

- [x] Add `var autoStretchPreview: AutoStretchPreviewConfig = AutoStretchPreviewConfig()` to `AlignConfig` (default `enabled = true` inherited from `AutoStretchPreviewConfig`)
- [x] Write integration test "enabled, mono": run pipeline with `debayer = DebayerConfig(enabled = false)` and `align.autoStretchPreview = AutoStretchPreviewConfig(enabled = true)`; assert at least one `_preview.jpg` exists in the aligned output directory; compare first preview against a reference image (`aligned_preview_mono`)
- [x] Write integration test "enabled, OSC": run pipeline with `debayer = DebayerConfig(enabled = true, bayerPattern = RGGB)` and `align.autoStretchPreview = AutoStretchPreviewConfig(enabled = true)`; assert at least one `_preview.jpg` exists; assert the preview image has exactly three channels (RGB); compare first preview against a reference image (`aligned_preview_osc`)
- [x] Run only the two new tests and confirm they fail (aligned directory has no `_preview.jpg` files)

### Acceptance criteria

- [x] `AlignConfig` compiles with the new `autoStretchPreview` field; all existing tests that construct `AlignConfig()` without arguments still compile (field uses a default value)
- [x] Two new test methods exist in `AstroProcessIntegrationTest`
- [x] Running only the two new tests produces assertion failures (no `_preview.jpg` files found)
- [x] All previously passing tests remain green (`./gradlew build` passes)

### Quality gates

- [x] `./gradlew build` passes (compilation + all existing tests green)
- [x] No Kotlin compiler warnings introduced

---

## Task 02-align-preview-implementation

Wire up preview generation in the align execution loop, add the negative "disabled" regression test, generate and visually verify reference images, and update `README.md`. After this task all three tests pass.

### Implementation steps

- [x] In the align loop, immediately after `ImageWriter.write(alignedImage, outputFile)`, add the preview block:
  - If `config.align.autoStretchPreview.enabled` is false: print "Skipping aligned preview (autoStretchPreview disabled)" and continue
  - Compute `previewFile` as `${outputFile.nameWithoutExtension}_preview.jpg` in the same directory
  - If `previewFile` already exists: print "Aligned preview already exists: $previewFile" and skip
  - Otherwise: apply `stretchAutoSTF(shadowClipping, targetBackground, perChannel)` using `config.align.autoStretchPreview` values; write with `ImageWriter`; print "Saving aligned preview $previewFile"
- [x] Write the negative regression test "disabled": run pipeline with `align.autoStretchPreview = AutoStretchPreviewConfig(enabled = false)`; assert zero `_preview.jpg` files exist in the aligned output directory
- [x] Run all three new tests; on first run the two enabled tests generate reference images in `test-results/`
- [x] Open the OSC reference PNG and visually confirm it is colour (not grey) and not inverted
- [x] Update the `align` section of `README.md` to document `autoStretchPreview` with all four sub-fields (`enabled`, `shadowClipping`, `targetBackground`, `perChannel`) and their defaults, matching the level of detail used for `stack.autoStretchPreview`
- [ ] Commit reference images alongside the code changes in the same commit

### Acceptance criteria

- [x] All three integration tests pass (two enabled + one disabled)
- [x] Mono test: `_preview.jpg` files exist alongside each aligned image in the aligned output directory
- [x] Disabled test: zero `_preview.jpg` files exist in the aligned output directory
- [x] OSC test: `_preview.jpg` files exist and each has exactly three channels (RGB, not single-channel grey)
- [x] Running the pipeline a second time prints "Aligned preview already exists" for every frame (idempotency)
- [x] `README.md` documents `align.autoStretchPreview` with all four fields and their defaults
- [ ] Reference images for all three tests are committed to `test-results/`

### Quality gates

- [x] `./gradlew test` passes (all tests green, zero regressions in existing tests)
- [x] No Kotlin compiler warnings introduced
