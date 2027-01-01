## Problem Statement

A mosaic is stitched from several panels onto one large canvas. Parts of the canvas are covered by no panel: the corners outside the (rotated) footprint, and the holes left by panels that could not be placed on the sky. The stitcher stores these areas as black (0).

The enhance steps cannot tell "no data" from "very dark sky". Background removal, white balance and the stretches measure the whole image, including the empty area. On the real 40-panel M8 mosaic this produced an unusable result: a purple field with concentric ellipses and no visible nebula. The user cannot get a usable picture from a mosaic, however well the panels were stacked and placed.

## Solution

The stitcher records which pixels are covered by at least one panel and saves this coverage mask together with the stitched image. The enhance stage uses the mask in two ways:

- The steps that measure the whole image look only at covered pixels, so the empty area no longer influences background, colour balance or stretch.
- The empty area is filled with smooth, plausible sky before the enhance steps run, so that filters and gradient fits see no hard black border and no halo. After the last step, the empty area is set back to black.

The final images show the real data, and the area outside the footprint and the holes are black in every output format. The behaviour is always on for mosaics, needs no configuration, and does not change normal (non-mosaic) runs. Re-enhancing a stored stitched image (`--from-stacked`) uses the saved mask, and a stitched image from an earlier version, which has no mask, gets a mask derived from its black pixels.

## User Stories

1. As an astrophotographer, I want the area outside the mosaic footprint to be ignored when the background is removed, so that the background model describes the sky and not the empty corners.
2. As an astrophotographer, I want the white balance to be computed from covered pixels only, so that the empty area does not tint the picture.
3. As an astrophotographer, I want the automatic stretch to be computed from covered pixels only, so that the nebula becomes visible instead of being flattened by the empty area.
4. As an astrophotographer, I want the linear percentile, sigmoid, generalized hyperbolic and target stretches to ignore the empty area, so that every stretch step gives the same result as on a mosaic that fills a rectangle.
5. As an astrophotographer, I want the high dynamic range combination to ignore the empty area, so that the exposure blending is driven by real sky.
6. As an astrophotographer, I want the output of the empty area to be black in tif, png and jpg, so that the picture honestly shows what was captured.
7. As an astrophotographer, I want holes left by panels that could not be placed to be black and not filled with invented sky, so that I can see which part of the sky is missing.
8. As an astrophotographer, I want no purple field and no concentric ellipses in the mosaic output, so that the nebula is visible and the picture is usable.
9. As an astrophotographer, I want no dark halo or bright ringing along the edge of the covered area after blur, sharpen, noise reduction and deconvolution, so that the footprint edge looks clean.
10. As an astrophotographer, I want no visible seam between the covered area and the black area, so that the picture looks natural.
11. As an astrophotographer, I want the mask to follow crop, rotate and scale steps, so that the black area stays exactly where the data ends.
12. As an astrophotographer, I want star extraction and star removal not to see duplicated stars in the empty area, so that star-based steps are not confused.
13. As an astrophotographer, I want `process --from-stacked` to use the saved mask, so that I can re-enhance a mosaic in minutes with correct results.
14. As an astrophotographer with a mosaic stitched by an earlier version, I want the mask to be derived from the black pixels, so that I do not have to re-stitch for hours.
15. As an astrophotographer, I want a log message when the mask was derived and not loaded, so that I know which source was used.
16. As an astrophotographer, I want a few real black pixels inside the footprint not to be treated as holes when the mask file exists, so that dark but real pixels are kept.
17. As an astrophotographer, I want the mask to be rewritten whenever the mosaic is stitched again, so that it always matches the stitched image.
18. As an astrophotographer, I want a rerun with unchanged panels to reuse the stitched image and its mask, so that reruns remain fast.
19. As an astrophotographer, I want no new configuration key, so that I do not have to learn or maintain another setting.
20. As an astrophotographer, I want normal (non-mosaic) runs to give exactly the same output as before, so that existing results stay reproducible.
21. As an astrophotographer, I want the annotated image to show annotations on the black area as on any other area without errors, so that the annotation stage keeps working on mosaics.
22. As an astrophotographer, I want the pipeline not to run out of memory because of the mask, so that the full-size canvas remains feasible.
23. As a maintainer, I want the filling of the empty area to be a self-contained function with its own tests, so that it can be verified without running the pipeline.
24. As a maintainer, I want the result of statistics steps to be independent of the size of the empty area, so that a regression is detected by a test and not by a bad picture.
25. As a maintainer, I want a test that every step that changes geometry keeps the mask aligned, so that a future step cannot silently misalign it.
26. As a user reading the documentation, I want the mosaic section to explain the black areas and the stored mask, so that I understand the output and the extra file.
27. As a user upgrading, I want the version history to say that mosaic output changed, so that I know why a rerun looks different.

## User Acceptance Tests

1. Given a synthetic mosaic with a large empty area and a smooth sky gradient, when the background is removed, then the corrected sky is flat and equals the result for the same sky without an empty area.
2. Given the same synthetic mosaic, when the automatic stretch is applied, then its parameters equal those of the sky alone, independent of the size of the empty area.
3. Given a mosaic with a hole, when the pipeline finishes, then every pixel in the hole and outside the footprint is exactly black in the output image.
4. Given a mosaic with a hole, when blur, sharpen, noise reduction and deconvolution are applied, then pixels right next to the black area differ from the same pixels in an image without a hole by no more than ordinary filter differences, and show no dark halo or bright ring.
5. Given a mosaic, when it is cropped, rotated by 90 degrees and scaled, then the black area in the output still matches the area without data.
6. Given a stored stitched mosaic and its mask, when `process --from-stacked` is run, then the output equals the output of the full run, and the log says the mask was loaded.
7. Given a stored stitched mosaic from an earlier version without a mask file, when `process --from-stacked` is run, then the area that is exactly black in all channels is treated as empty, and the log says the mask was derived.
8. Given a mask file and a stitched image with a few exactly black pixels inside the footprint, when the mosaic is enhanced, then those pixels are treated as sky.
9. Given a mosaic stitched twice with unchanged panels, when the second run starts, then the stitched image and the mask are reused and not recalculated.
10. Given a normal single-field stack without a mask, when the pipeline runs, then its output is identical to the output of the previous version.
11. Given the real 40-panel M8 mosaic, when `process --from-stacked` is run at scale 0.35, then the user opens the output and confirms: the nebula is visible, there are no concentric ellipses, and the area outside the footprint and the holes are black.
12. Given the annotate stage is enabled on the mosaic, when the pipeline finishes, then the annotated image is produced without errors.

## Definition of Done

- All user acceptance tests pass, including the visual check of the real M8 mosaic by the user, with the date recorded in the implementation notes.
- The mosaic output no longer shows the purple field or concentric ellipses.
- Uncovered pixels are exactly black in all output formats.
- Non-mosaic runs give identical output, and the existing test suite passes without regression.
- No new configuration key was added, and the configuration schema file is unchanged.
- The mosaic section of the README describes the black areas, the mask file and the fallback for old stitched images.
- The unreleased version entry names the change in one sentence for the user.
- The memory needed for the full-size M8 canvas stays within the existing canvas guard.

## Out of Scope

- Transparency (alpha channel) in png or tif outputs.
- The four panels that fail alignment, and rejecting or down-weighting bad panels (star trails, one or two frames).
- The dead header WCS fallback, `stars` and `archive` behaviour for mosaics, the default output name, and the fragility of the panel fingerprint.
- Gradient removal beyond the existing offset and plane matching, and flat-field replacement.
- A config switch to turn the mask off, or to restore the old behaviour.
- Automated tests on the real M8 data.

## Further Notes

- The real-data check is manual by decision: automation covers objective properties on synthetic mosaics, and the user judges the M8 image.
- The mask is meant to be binary. Feathered seams between panels are not covered by the mask and stay as they are.
- A small erosion of the mask (about 2 pixels) is allowed to hide the boundary of the covered area. The exact width is a tuning decision during implementation and should be confirmed on the M8 image.
- The mosaic work is not on `origin` yet, and version 5.7.0 may need to be renumbered if another branch releases 5.7.0 first.

---

## Technical Annex
> Written against codebase as of: 2026-12-31 (commit 40cb645)

### Architectural Decisions

- **Mask source.** `StitchedMosaic` in `astro/mosaic/Stitch.kt` already holds `panelCount: ByteArray` and `coverage(x, y)`. Expose it as a mask (`Matrix` of 0/1, or a small `CoverageMask` type) via a new accessor on `StitchedMosaic`. No change to the stitching algorithm.
- **Mask file.** `stitchMosaic()` in `AstroProcess.kt` writes the mask next to the stitched image. **Naming caution:** `stitchMosaic()` and `processAstroFromStacked` select files with `name.startsWith("mosaic_stacked_")` and `extension == "fits"` (`existingStitched.singleOrNull()` would fail with two files, and `findStackedMetadataFile` may match). Use a name outside that prefix (for example `mosaic_coverage_<N>.fits`), and delete it explicitly together with the old `mosaic_stacked_*` files before a new stitch. Record the mask file name in `StackedMetadata` (new optional field, nullable for old files) so `--from-stacked` finds it. Check that the metadata reader tolerates the new field in both directions.
- **Fallback.** If the mask file is missing or not named in the metadata, derive the mask as "pixel is exactly 0 in all channels" and log `The coverage mask was derived from black pixels`. When the file is present it is always used.
- **Scope of use.** The mask exists only for mosaic runs (stitched image or `--from-stacked` of a mosaic metadata). `enhanceStackedImage(...)` in `AstroProcess.kt` gets an optional `coverage` parameter. For non-mosaic runs it is `null` and every code path stays unchanged, so output is identical.
- **Fill.** New core function `fillUncovered(image: Image, mask: Matrix): Image`, in `core/` (no astro specifics), implementing push-pull: build a mask-weighted image pyramid, fill by pulling the weighted average up from the coarsest level, blend into uncovered pixels only. Large holes fade towards the covered median. Covered pixels are returned unchanged. Memory: operate on downsampled copies and one full-size output, in the same spirit as `sampleValues`, to respect the canvas guard (`checkCanvasFits`, `imageCopiesOfEnhance`). Account for the mask (1 byte per pixel) and the fill in the copy count if the guard needs it.
- **Erosion (optional).** Erode the mask by about 2 pixels before the final restore, so the black boundary hides interpolation edge effects. The width is a constant to tune on M8.
- **Chain.** At the start of the enhance chain: `image = fillUncovered(image, mask)`. After the last step (and before output, annotation and any `addToHighDynamicRange` capture): `image = applyMask(image, mask)`, which sets uncovered pixels to 0 in every channel.
- **Statistics steps read the mask.** In the step loop (`AstroProcess.kt` around lines 3170–3360) pass the mask to: `LinearPercentile`, `RemoveBackground`, `AutoStretch`, `Whitebalance`, `TargetStretch`, `Sigmoid`, `GHS`, `HighDynamicRange`. Implement through optional parameters of the underlying functions (for example a `mask: Matrix? = null` on `stretchAutoSTF`, `stretchLinearSigmaClipped` / `sampleValues`, the background model fit and the white balance statistics), so that `null` keeps the current behaviour. `Image.sampleValues(maxCount, channels)` in `core/image/values/ValueFunctions.kt` and `stretchAutoSTF` in `color/Stretch.kt` are the natural first places for a mask-aware sampling. The HDR chain in `HdrCalibration.kt` (`runHdrChain` and `combineHighDynamicRange`) needs the same mask.
- **Geometry steps.** `Crop`, `Rotate` and `Scale` transform the mask with the image. The pixel transforms already exist for these steps (`PixelTransform.translate`, `scale`, around line 1279). Scale uses nearest-neighbour or threshold at 0.5 to keep the mask binary.
- **Other steps unchanged.** Because the empty area is filled, spatial filters, `ExtractStars`, `RemoveStars`, `Deconvolve`, `TGVDenoise` and the rest need no mask awareness.
- **Annotate / output.** They receive the already restored image. Check that nothing in `annotate` assumes non-zero pixels.
- **Reuse path.** The branch in `stitchMosaic()` that reuses an unchanged stitched image (`enhanceStackedImage(ImageReader.read(existingStitched.single()), …)`) loads the mask with the same rule as `--from-stacked`.
- **Config and version.** No new key, so `ConfigSchemaTest` and `config-schema.txt` are unaffected. Add a bullet to the unreleased 5.7.0 entry in `src/main/resources/version-history.yaml` (visibly different output: minor). Update the mosaic section of `README.md`, including the mask file, black areas and the derived fallback.

### Automated Testing Decisions

- A good test checks external behaviour on small synthetic data (a known sky, a known empty area) and asserts properties such as "result is independent of the size of the empty area" and "uncovered pixels are exactly 0", not internal data structures.
- **Unit tests (core):** `fillUncovered` (covered pixels unchanged, no step at the border, large hole fades towards the median, all-covered and all-empty edge cases, per-channel); `applyMask`; mask erosion; mask scaling/rotation/crop helpers.
- **Unit tests (statistics):** for each mask-aware step (`stretchAutoSTF`, linear percentile, sigmoid, GHS, target stretch, background removal, white balance, HDR combine) compare the result on an image with an empty area to the result on the sky alone.
- **Integration tests:** extend the mosaic integration tests in `astro/mosaic/` (`MosaicStitchIntegrationTest`, `MosaicIncrementalRerunIntegrationTest`, `MosaicRerunPlateSolveIntegrationTest` as prior art) with: mask file written and reloaded, `--from-stacked` with and without mask file, derived-mask log message, real black pixels with a mask file, rerun reuse, a mosaic with a hole where output is exactly 0, a geometry-step chain (`Crop`, `Rotate`, `Scale`), and a non-mosaic run unchanged.
- **Regression:** existing reference images must stay identical for non-mosaic tests. New reference images for a mosaic with a hole must be opened and checked visually, per `CLAUDE.md`.
- **Memory:** a test in the style of `MosaicCanvasMemoryGuardTest` / `MosaicStitchMemoryTest` that the mask and fill do not break the canvas guard.
- **Not automated:** the real 40-panel M8 check, done manually with `--from-stacked` at scale 0.35, by viewing the output; record the date in the implementation notes.
- Run Gradle tasks one at a time, with `E:/Astro/_tmp` as the temporary directory, as in the earlier work.
