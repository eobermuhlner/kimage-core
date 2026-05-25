# PRD: autoStretchPreview for the Align Step

## Problem Statement

After the align step, the `astro-process/aligned/` directory contains one full-resolution calibrated frame per input light. These frames are in raw floating-point format (linear, pre-stretch, possibly a Bayer mosaic for OSC cameras) and cannot be meaningfully inspected with a standard image viewer. The user has no quick way to scan the aligned frames for problem images (bad alignment, satellite trails, cloud passes, or sudden focus shifts) before committing to a stack that could take many minutes.

The stacking step already solves the analogous problem by writing a `_preview.jpg` alongside the stacked result using `autoStretchPreview`. No equivalent exists for the per-frame aligned output.

## Solution

Extend `AlignConfig` with an `autoStretchPreview` field (the same `AutoStretchPreviewConfig` type already used by `StackConfig`). When enabled, the pipeline writes a JPEG preview alongside every newly-written aligned frame. For OSC cameras the preview is first debayered with the SuperPixelHalf algorithm (cheap, half-resolution colour result) before the autoSTF stretch is applied. Mono frames bypass debayering. The previews allow the user to open any aligned directory in a file browser and immediately see colour-correct, contrast-stretched thumbnails of every frame.

## User Stories

1. As an astrophotographer, I want preview JPEGs written next to each aligned frame, so that I can quickly scan all aligned frames in a file browser without needing PixInsight or a FITS viewer.
2. As an astrophotographer, I want previews to show correct colours for OSC (one-shot colour) cameras, so that I can tell whether a frame has a green cast, strong gradients, or blown channels.
3. As an astrophotographer with a mono camera, I want previews to work correctly without a debayer step, so that I do not need to change any config when switching between camera types.
4. As an astrophotographer, I want the preview to be automatically contrast-stretched, so that dim nebulae and faint stars are visible even on a linear raw frame.
5. As an astrophotographer, I want previews to be skipped for frames that already have them, so that re-running the pipeline after adding new frames does not regenerate previews for frames that were already processed.
6. As an astrophotographer, I want the align preview to be enabled by default, so that I get previews without any explicit configuration.
7. As an astrophotographer, I want to be able to disable align previews, so that I can speed up pipeline runs on slow storage or when disk space is limited.
8. As an astrophotographer, I want to control the autoSTF shadow clipping and target background for the align preview, so that I can tune the stretch for difficult targets independently of the stack preview settings.
9. As an astrophotographer, I want the per-channel stretch option available for align previews, so that I can apply channel-independent stretching to reveal colour in monochrome-like OSC frames.
10. As an astrophotographer, I want the preview file named with a `_preview.jpg` suffix matching the aligned frame name, so that frame and preview files sort together in any file browser.
11. As an astrophotographer, I want a clear console message for each preview written or skipped, so that I can follow pipeline progress and diagnose issues.
12. As a user reading the documentation, I want the `align.autoStretchPreview` config block documented in `README.md`, so that I can discover and configure it without reading source code.

## Implementation Decisions

### Config change

`AlignConfig` gains a new field:

```
autoStretchPreview: AutoStretchPreviewConfig = AutoStretchPreviewConfig()
```

`AutoStretchPreviewConfig` is the existing shared type with fields `enabled`, `shadowClipping`, `targetBackground`, and `perChannel`. No new config class is needed. Defaults (`enabled = true`, `shadowClipping = 2.8`, `targetBackground = 0.1`, `perChannel = false`) are inherited unchanged from the existing type.

### Preview generation site

Preview generation is added inside the existing block that runs when an aligned image is successfully written — immediately after `ImageWriter.write(alignedImage, outputFile)`. It does **not** run when the aligned file is reused from a previous run (the early-return path).

The skip-if-exists guard (`if (previewFile.exists())`) mirrors the stack implementation, so reruns that find an existing preview leave it unchanged.

### Debayer logic

When `config.format.debayer.enabled` is true, the aligned image is debayered with `DebayerInterpolation.SuperPixelHalf` and the configured `bayerPattern` before the autoSTF stretch is applied. This matches the pattern already used in `analyzeImageQuality`. When `config.format.debayer.enabled` is false (mono), the image is passed to the stretch directly.

The debayered/stretched image is used only for the JPEG preview; the full-resolution aligned file written to disk is unaffected.

### Output file

- Name: `${alignedFile.nameWithoutExtension}_preview.jpg`
- Directory: same directory as the aligned file (`config.align.alignedOutputDirectory`)
- Format: JPEG (written via `ImageWriter`, which dispatches on extension)

### Console output

- Written: `"Saving aligned preview $previewFile"`
- Already exists: `"Aligned preview already exists: $previewFile"`
- Feature disabled: `"Skipping aligned preview (autoStretchPreview disabled)"` — printed once per frame, matching stack log style.

### README

The `align` section of `README.md` is updated to document the `autoStretchPreview` config block (fields and defaults), matching the level of detail already present for `stack.autoStretchPreview`.

### Workflow templates

Default workflow YAML templates (`osc-broadband.yaml`, `mono-rgb.yaml`, `osc-small-object.yaml`) are not changed; they rely on the `enabled = true` default, consistent with how stack previews are handled.

## Testing Decisions

Tests live in `AstroProcessIntegrationTest` and follow the `assertAstroProcess` / `assertReferenceImage` reference-image harness established for the three existing stack preview tests (lines 1389–1490 of that file). Good tests here check **observable file-system output** (presence/absence of `_preview.jpg` files, image dimensions, pixel content via reference comparison) rather than implementation details such as which debayer algorithm was called.

### Tests to write

1. **Enabled, mono (debayer off)**: pipeline produces at least one `_preview.jpg` in the aligned directory; the first preview matches a reference image (`aligned_preview_mono`).
2. **Disabled**: pipeline produces zero `_preview.jpg` files in the aligned directory when `autoStretchPreview = AutoStretchPreviewConfig(enabled = false)`.
3. **Enabled, OSC (debayer on)**: pipeline produces at least one `_preview.jpg`; the preview is RGB (three channels), confirming debayering occurred; the first preview matches a reference image (`aligned_preview_osc`).

For the OSC test, `createRandomAstroImages` is used with a Bayer-patterned synthetic input (or debayer enabled with any test PNG input and `DebayerConfig(enabled = true, bayerPattern = RGGB)`). The reference image is generated on first run and committed; subsequent runs verify pixel-for-pixel identity.

## Out of Scope

- Previews for calibration frames (bias, dark, flat masters) — those live in different directories managed by `CalibrateConfig`.
- Previews for the reference frame only (all frames get previews, as decided).
- Automatic cleanup or deletion of stale previews when aligned frames are removed.
- Any quality-based filtering of previews (e.g., skip frames with quality below a threshold).
- Changing the output format from JPEG to any other format.
- Adding preview support to any other pipeline stage beyond align.

## Further Notes

- SuperPixelHalf produces a half-resolution image (width/2 × height/2). For typical astro frames (e.g., 6252 × 4168) the JPEG preview will be ~3126 × 2084 — still plenty of detail for visual inspection.
- The FWHM-scale-back trick used in `analyzeImageQuality` (multiply FWHM by 2 after SuperPixelHalf) is not needed here because the preview is for visual inspection only, not measurement.
- Because previews are JPEG and the aligned files are TIFF/FIT, users can easily distinguish them in any file listing by extension.
- After adding the OSC test, open the reference PNG in `test-results/` and visually confirm the colour preview looks reasonable (not grey or inverted) before committing, as required by CLAUDE.md.
