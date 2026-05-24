# PRD: Auto-Stretched Preview Images for Stacked Outputs

## Problem Statement

After stacking, the raw stacked images (e.g. `.tif`) are linear, low-contrast files that look almost black in any standard image viewer. Users must load them into a separate tool (PixInsight, GIMP, etc.) and manually apply a stretch just to see whether the stack succeeded. The same problem applies to the max-stack auxiliary image used for alignment diagnosis. This friction slows down the feedback loop during session review.

## Solution

Immediately after writing each stacked output file, the pipeline also writes an auto-stretched JPEG preview alongside it in the same directory. The preview applies the AutoSTF (Median Absolute Deviation–based Screen Transfer Function) to bring the image into a viewable range. This is opt-out rather than opt-in — the feature is enabled by default, requiring no config change for existing users.

## User Stories

1. As an astrophotographer, I want a JPEG preview automatically generated next to each raw stacked file, so that I can immediately assess whether the stack succeeded in any file browser.
2. As an astrophotographer, I want a JPEG preview generated for the max-stack file as well, so that I can quickly spot alignment problems (streaked or elongated stars) without loading the raw TIFF.
3. As an astrophotographer, I want the preview to be auto-stretched using the same AutoSTF algorithm used in the enhance pipeline, so that the preview is visually consistent with what I would get after processing.
4. As an astrophotographer, I want the preview files to be clearly named (e.g. `m42_stacked_15_preview.jpg`), so that they are easy to distinguish from the archival stacked files.
5. As an astrophotographer, I want preview generation to be skippable on re-runs if the preview file already exists, so that resume behavior is consistent with the rest of the pipeline.
6. As a power user, I want to disable preview generation via config, so that I can suppress it in automated or headless pipelines where previews are unwanted.
7. As a power user, I want to tune the stretch parameters (shadowClipping, targetBackground, perChannel) in the config, so that I can adjust the preview for unusually dark or bright targets.
8. As a pipeline developer, I want the auto-stretch logic for preview generation to reuse the existing `stretchAutoSTF` function, so that there is no duplicated stretch implementation to maintain.

## Implementation Decisions

### Config: new `autoStretchPreview` field on `StackConfig`

Add a new optional sub-config `autoStretchPreview` to the existing `StackConfig` data class. When present (non-null), preview generation is active; `enabled: true` is the default. The sub-config reuses the existing `AutoStretchConfig` shape (shadowClipping, targetBackground, perChannel) and adds a single `enabled` Boolean flag.

Example YAML:
```yaml
stack:
  algorithm: sigmaClipMedian
  autoStretchPreview:
    enabled: true
    shadowClipping: 2.8
    targetBackground: 0.1
    perChannel: false
```

To disable:
```yaml
stack:
  autoStretchPreview:
    enabled: false
```

### Config class shape

A new `AutoStretchPreviewConfig` data class is introduced (rather than reusing `AutoStretchConfig` directly) to own the `enabled` flag cleanly. Its stretch parameters mirror those of `AutoStretchConfig` with identical defaults.

### Output location and naming

Preview files are written to the same directory as the raw stacked files (`stackedOutputDirectory`, default `astro-process/stacked/`). Naming follows a `_preview` suffix before the extension:

- Raw stack: `{stem}_stacked_{count}.tif` → Preview: `{stem}_stacked_{count}_preview.jpg`
- Max stack: `{stem}_stacked-max_{count}.tif` → Preview: `{stem}_stacked-max_{count}_preview.jpg`

The `.jpg` extension is hardcoded (not derived from `outputImageExtension`).

### Writing location in pipeline

Preview files are written inside the stacking block in `AstroProcess`, immediately after `ImageWriter.write(stackedImage, outputStackedFile)` and after the max-stack write, within the same `if (!outputStackedFile.exists() || dirty)` branch — so previews are only generated when the raw stacked file itself is (re-)generated.

### Resumability / skip logic

A separate exists-check is performed for each preview file before writing it. If the preview JPEG already exists, it is skipped (with a log message). This is independent of the raw-stack exists-check, so a preview can be regenerated without re-stacking by deleting only the preview file.

### Stretch application

Apply `image.stretchAutoSTF(shadowClipping, targetBackground, perChannel)` to a copy of the stacked image, then write the result as JPEG. The source image is not mutated.

### README update

The `stack:` configuration section in `README.md` must be updated to document the new `autoStretchPreview` sub-config and its parameters.

## Testing Decisions

**What makes a good test:** Tests should verify observable pipeline outputs (files written, file names, pixel content) rather than internal method calls. Do not test that `stretchAutoSTF` is called; test that a JPEG file with the expected name appears after running the pipeline.

**Module to test:** The stacking stage of `AstroProcess` via `AstroProcessIntegrationTest` / `AbstractAstroProcessIntegrationTest`.

**Prior art:** Existing tests in `AstroProcessIntegrationTest` call `assertAstroProcess(config)` which runs the full pipeline against test inputs and verifies reference images. A new test should:
1. Configure `stack.autoStretchPreview` with `enabled = true`
2. Run `assertAstroProcess(config)`
3. Assert that `_preview.jpg` files exist for both the stacked and max-stacked outputs in the stacked output directory

A second test should verify that when `enabled = false`, no preview files are written.

The reference-image harness (`assertReferenceImage`) is used to pin the visual content of the preview JPEG on first run, with subsequent runs verifying pixel-for-pixel identity. After adding the test, the generated reference PNG must be visually inspected to confirm correct stretch appearance before committing.

## Out of Scope

- Preview generation at the output stage (after enhance pipeline).
- Configurable preview file format (JPEG is hardcoded).
- Separate stretch algorithm choices for preview (AutoSTF only; sigmoid, GHS, etc. are not exposed here).
- Preview generation for calibration master frames (bias, dark, flat).
- Per-frame preview when `stack.perFrame = true` (may be added later).

## Further Notes

- The max-stack image (`stackedMaxImage`) is only produced when the stacking block is entered (i.e., when the raw stack is regenerated). Preview generation for max follows the same lifecycle — if the max image was not produced in this run, no max preview is written either.
- The preview JPEG quality should use the default `ImageWriter` quality for JPEG (no special tuning needed).
- `AutoStretchConfig` already exists in `AstroProcess.kt` and is used by the enhance pipeline — do not modify it. `AutoStretchPreviewConfig` is a parallel, standalone data class.
