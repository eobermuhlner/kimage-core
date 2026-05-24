# Tasks: Auto-Stretched Preview Images for Stacked Outputs

Feature slug: `stacked-auto-stretch-preview`

---

## Task 01-stacked-output-preview

Write an auto-stretched JPEG preview file next to the main stacked output whenever the pipeline runs the stacking stage. Introduces `AutoStretchPreviewConfig`, wires it into `StackConfig` as an opt-out default, applies `stretchAutoSTF` to a copy of the stacked image, writes the result as `_preview.jpg`, and skips if the preview already exists. Documents the new config in README.

### Implementation steps

- [x] Write failing integration test: configure `stack.autoStretchPreview` with `enabled = true`, run `assertAstroProcess`, assert that a `_preview.jpg` file exists in `stackedOutputDirectory` alongside the main stacked `.tif`
- [x] Run test to confirm it fails (preview file not yet written)
- [x] Add `AutoStretchPreviewConfig` data class to `AstroProcess.kt` with fields: `enabled: Boolean = true`, `shadowClipping: Double = 2.8`, `targetBackground: Double = 0.1`, `perChannel: Boolean = false`
- [x] Add `var autoStretchPreview: AutoStretchPreviewConfig = AutoStretchPreviewConfig()` to `StackConfig` (non-null default enables opt-out behavior)
- [x] Inside the stacking block, after `ImageWriter.write(stackedImage, outputStackedFile)`: derive preview filename by replacing the extension with `_preview.jpg`, add exists-check (log skip message and skip if present), else apply `image.stretchAutoSTF(...)` on a copy of the stacked image and write result as JPEG
- [x] Run failing test; confirm it passes
- [x] Update `README.md` `stack:` section to document `autoStretchPreview` and all its parameters with an example YAML block
- [x] Run all tests to confirm no regression

### Acceptance criteria

- [x] After running the pipeline with the default config, a `{stem}_stacked_{count}_preview.jpg` exists in `stackedOutputDirectory` alongside the `.tif`
- [x] The preview JPEG is a non-empty, valid JPEG image (assertReferenceImage passes on the content)
- [x] On a second run with the preview file already present, the pipeline logs a skip message and the preview file's last-modified timestamp is unchanged
- [x] When the stacking block is skipped entirely (stacked output already exists, `dirty = false`), no preview file is written
- [x] The source stacked image is not mutated (preview is written from a separate stretched copy)

### Quality gates

- [x] Project compiles with no new warnings
- [x] New integration test for this task passes
- [x] All existing tests pass without modification

---

## Task 02-max-stack-preview

Depends on: `01-stacked-output-preview`

Extend preview generation to the max-stack auxiliary output using the same `AutoStretchPreviewConfig` settings. The max-stack preview follows identical naming, skip, and stretch logic as the main stacked preview.

### Implementation steps

- [x] Write failing integration test: run pipeline with default config, assert that `{stem}_stacked-max_{count}_preview.jpg` exists in `stackedOutputDirectory` alongside the max-stack `.tif`
- [x] Run test to confirm it fails (max-stack preview not yet written)
- [x] Inside the `stackedMaxImage?.let` block, after `ImageWriter.write(it, outputStackedMaxFile)`: add the same preview write logic — derive filename, exists-check with log, apply `stretchAutoSTF` on a copy, write as JPEG
- [x] Run failing test; confirm it passes
- [x] Run all tests to confirm no regression

### Acceptance criteria

- [x] After running the pipeline with default config, a `{stem}_stacked-max_{count}_preview.jpg` exists in `stackedOutputDirectory`
- [x] The max-stack preview JPEG is a non-empty, valid JPEG image (assertReferenceImage passes on the content)
- [x] On a second run, the pipeline logs a skip message for the max-stack preview and does not overwrite it
- [x] When the stacking block is skipped entirely (dirty=false), no max-stack preview is written (same lifecycle as the main stacked preview)

### Quality gates

- [x] Project compiles with no new warnings
- [x] New integration test for this task passes
- [x] All existing tests pass without modification

---

## Task 03-disable-preview-config

Depends on: `01-stacked-output-preview`, `02-max-stack-preview`

Allow preview generation to be suppressed entirely via `autoStretchPreview.enabled: false`. When disabled, no JPEG files are written for either stacked or max-stack outputs. Documents the disabled-config example in README.

### Implementation steps

- [x] Write failing integration test: configure `stack.autoStretchPreview` with `enabled = false`, run pipeline, assert that no `_preview.jpg` files exist in `stackedOutputDirectory`
- [x] Run test to confirm it fails (previews are currently always written) — guard was already present from Task 01; test passed immediately
- [x] Guard all preview-write calls (main stack and max-stack) with `if (autoStretchPreview.enabled)` check — already in place from Task 01; added `else` log messages
- [x] Run failing test; confirm it passes
- [x] Run all tests to confirm no regression
- [x] Update `README.md` to show the `enabled: false` YAML example in the `autoStretchPreview` section

### Acceptance criteria

- [x] When `autoStretchPreview.enabled = false`, no `_preview.jpg` files are written for either stacked or max-stack outputs
- [x] When `autoStretchPreview.enabled = true` (explicit), both previews ARE written (confirms the flag actively controls the feature)
- [x] When `autoStretchPreview` is entirely absent from YAML (default config), previews ARE written (opt-out behavior confirmed)
- [x] Pipeline logs indicate preview generation is disabled when `enabled = false`

### Quality gates

- [x] Project compiles with no new warnings
- [x] New integration test for this task passes
- [x] All existing tests pass without modification
