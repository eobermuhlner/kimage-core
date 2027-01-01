
## Task 01-mask-saved-filled-and-restored-black
- New core file `core/image/mask/CoverageMask.kt`: `fillUncovered(image, mask)` (push-pull, per channel, coarsest level = median of covered pixels), `applyMask(image, mask)`, `COVERED_THRESHOLD`. Mask = `Matrix` rows=height, cols=width, covered if > 0.5.
- `StitchedMosaic.coverageMask()` (Stitch.kt) returns a FloatMatrix 0/1; `writeCoverageMask` / `readCoverageMask` in Stitch.kt (single-channel FITS, read back via first channel).
- Mask file `mosaic_coverage_<N>.fits` in the stacked dir; deleted together with `mosaic_stacked_*` before a new stitch and in the abort branch. Named in new optional `StackedMetadata.coverageFile` (JSON key `coverageFile`, null when absent).
- `AstroProcess.enhanceStackedImage(..., coverage: Matrix? = null)`: fills `sourceRegistry["main"]` before the steps; `restoreUncovered` (applyMask) runs after the non-branch steps and on every leaf branch before output/annotate. If sizes differ (geometry steps, task 02) it logs a warning and skips the restore.
- `loadCoverageMask(dir, metadata)` in AstroProcess logs "The coverage mask was loaded from ..." (reuse path, `--from-stacked`, and fresh stitch). No derived fallback yet (task 03): missing field means mask = null.
- `checkCanvasFits` now adds 20 bytes/pixel for the float mask and fill temporaries (`MASK_AND_FILL_BYTES_PER_PIXEL`).
- Existing `MosaicStitchIntegrationTest` filtered all `*.fits` in the stacked dir: now filters by `mosaic_stacked_` prefix (the mask is also a fits file).
- Tests: `MosaicCoverageMaskIntegrationTest` (gap + rotated panel, blur-at-edge test fails without the fill), `FillUncoveredTest`, `ApplyMaskTest`, guard test in `MosaicCanvasMemoryGuardTest`.
- Not done (belongs to later tasks): version-history/README entry, derived mask, erosion, geometry steps. Test logs are read from the newest file in `astro-process/logs`; runs in tests sleep 1.1 s so log file names (second resolution) differ.
- Compile warnings: 0 before and after (clean `--rerun-tasks`). Full `./gradlew test`: 1509 tests, only the 2 stale-filter failures, fixed and re-run green.

## Task 02-geometry-steps-keep-mask-aligned
- AstroProcess.kt: new internal `transformGeometryStep(image, step, scaling?)` (shared Crop/Rotate/Scale code, used by the step loop for the image and for the mask) and `transformCoverageMask(mask, step, outW, outH)`: geometry steps transform the mask as an RGB image with Scale forced to Nearest, binarised at COVERED_THRESHOLD; any other step keeps it; returns null if the size does not match the image (no stale mask).
- `processEnhanceSteps(..., inputMask: Matrix? = null)` carries `mask` through the loop (also when a step result is read from the cache) and returns it in `EnhanceResult.mask` (4th field); a null result logs a warning. `enhanceStackedImage` passes the mask into common steps, branches and sub-branches; `restoreUncovered(image, mask)` uses the mask of the result, so the size-mismatch warning from task 01 now only occurs for unknown size changes.
- Deviation: the sub-chain helpers (stars/luminance/color/channel/mask branches, which call `processEnhanceSteps(...).image`) are not given the mask; the outer step is checked by size, so a sub-chain that changes geometry drops the mask with a warning instead of keeping it aligned.
- Free rotation: pixels that fall outside the source stay 0 in the image and are uncovered in the mask (same `applyTransformationToImage`).
- Tests (MosaicCoverageMaskIntegrationTest): crop (exact), rotate 90/180/270 (exact), rotate 20 deg and scale 2.0/0.5 (within 1 pixel), guard test on `transformCoverageMask`. One test per scale factor: a second run in the same directory reuses the cached enhance step files.
- Tests were written after the implementation (not red-first) because the branches were refactored together; they do exercise the production code path.
- Compile warnings 0; full `./gradlew test` green.

## Task 03-derived-mask-for-old-stitched-images
- `deriveCoverageMask(image)` in core `CoverageMask.kt`: uncovered = exactly 0 in all channels.
- `AstroProcess.loadCoverageMask(directory, metadata, image)` now takes the stitched image: file named and present -> load ("The coverage mask was loaded from"); named but missing -> warn "does not exist" then derive; no field -> derive only if `metadata.stackedFile` starts with `mosaic_stacked_` (so non-mosaic `--from-stacked` stays mask-free); derive logs "The coverage mask was derived from black pixels ...". A user-supplied non-`mosaic_stacked_` image of a mosaic therefore gets no mask.
- Tests in `MosaicCoverageMaskIntegrationTest` (derived, mask file keeps black pixels as sky, missing file fallback) and `ProcessFromStackedIntegrationTest` (non-mosaic has no mask log). Red first confirmed (3 mosaic tests failed before implementing).
- Gotcha: from-stacked reuses cached `astro-process/enhanced` step results regardless of mask source; tests delete that dir between runs. Do not put "coverage mask" in test names: the temp path is in the log.
- Full test green (13m), compile warnings 0 before and after.

## Task 04-stretches-ignore-uncovered-area
- `Image.sampleValues(maxCount, channels, mask: Matrix? = null)` (ValueFunctions.kt): with a mask samples only covered pixels, stride over covered count so the cap holds; `null` path unchanged.
- `Image.histogram(mask)` and `stretchLinearPercentile(min, max, histogram: Histogram? = null, mask)` (Stretch.kt; histogram param is now nullable, default measured with the mask); `stretchAutoSTF(..., mask)`; `stretchToTarget(..., mask)` (ValueHistogram skips uncovered).
- Step loop in AstroProcess passes the current `mask` to LinearPercentile (also the `measure` crop: mask cropped with swapped row/col order), AutoStretch, TargetStretch.
- Deviation: Sigmoid, GHS and ArcSinh are pointwise with fixed parameters and measure nothing, so they need no mask; a characterization test (passes already) documents this. The HDR chain's `stretchLinearPercentile` call is left for task 06.
- Tests: `StretchMaskTest` (astro/color), extra tests in `SampleValuesTest`, `auto stretch of the mosaic measures only covered pixels` in MosaicCoverageMaskIntegrationTest (needs `lightNoise`: a noise-free sky has MAD 0 and AutoStretch degenerates). Red first: compile failure on the missing `mask` parameter.
- Full `./gradlew test` green (13m37s), existing reference images unchanged; compile warnings 0 before and after.

## Task 05-background-and-whitebalance-ignore-uncovered-area
- `getFixPointValues(fixPoints, medianRadius, mask: Matrix? = null)` (Interpolate.kt): with a mask, points whose pixel is uncovered are dropped and the median is taken over covered pixels of all channels (`Image.medianAround(x, y, radius, mask)`), like the existing null path which (quirk) takes the median over all channels. Step loop warns and leaves the image unchanged if no fix point is covered.
- `removePolynomialBackground(..., samplePoints, mask)`: sample points in the uncovered area are dropped, samples use covered pixels only.
- `applyWhitebalanceGlobal(min, max, mask)` and `applyWhitebalanceLocal(points, radius, mask)` (Whitebalance.kt) measure covered pixels only. `calibrateStarColors(settings, mask)`, `measureStarColors`, `collectStarColors` (stars on uncovered pixels skipped), `applyGainsAboveSky(gains, limit, mask)` (sky tiles without covered pixels skipped, tile medians over covered pixels), `calibrateCatalogColors(..., mask)`.
- Step loop (AstroProcess) passes `mask` to RemoveBackground (both methods) and all four measuring white balance types. `mask = null` paths are unchanged code.
- Tests: `BackgroundMaskTest`, `WhitebalanceMaskTest` (core), `WhitebalanceStarMaskTest`. Red first = compile errors on the missing mask parameters. No step-loop integration test added (wiring is direct).
- Compile warnings 0 before and after; full `./gradlew test` green (24m40s; needs a long background timeout).

## Task 06-hdr-ignores-uncovered-area
- HdrCalibration.kt: optional `mask: Matrix?` on `hdrChainLevels`, `hdrSkyMode` (block medians skip blocks touching uncovered pixels), `applyHdrLevels`, `applyHdrChain`, `hdrChainExposures`, `combineHighDynamicRange(..., mask)`, `solveHdrChain(image, steps, mask)` (the 200px sample also samples the mask). The chain's LinearPercentile/AutoStretch pass the mask (resolves the call left from task 04).
- core `highDynamicRange(..., mask)` (HighDynamicRange.kt): uncovered pixels skip weights and stay 0 in the result; same code path for the disk-backed array.
- AstroProcess: `solveHdrTargets(..., mask)` and the HighDynamicRange step pass the current mask; exposures in `hdrSourceImages` stay filled, result is black in the uncovered area (and restored at the end anyway).
- Tests: `HdrMaskTest` (process), HDR test in MosaicCoverageMaskIntegrationTest, HDR-chain guard test in MosaicCanvasMemoryGuardTest (guard code unchanged: copies and mask bytes were already counted). Red first = compile errors on the missing mask parameters.
- Gotcha: the unmasked 5th percentile sky equals 0 only if the hole is above 5 percent of the area.
- Compile warnings 0 before and after; full test green (28m); no reference images changed.

## Task 07-clean-edge-without-halo
- core `CoverageMask.kt`: `COVERAGE_EDGE_ERODE_PIXELS = 2` and `erodeMask(mask, pixels)` (binary, square neighbourhood, image border is not an edge). Applied only in `restoreUncovered` (AstroProcess.kt): `applyMask(image, erodeMask(mask, COVERAGE_EDGE_ERODE_PIXELS))`. The fill still uses the uneroded mask; the derived/loaded mask file is unchanged.
- The filters (Blur, Sharpen, UnsharpMask, ReduceNoise, TGV, RL/Wiener deconvolution) and the star detection already passed on the filled image (tests `FilterEdgeHaloTest`, `FilledAreaStarsTest` were green from the start, they are characterization tests); red first only for erosion (`ErodeMaskTest`, compile failure) and the seam/band test in MosaicCoverageMaskIntegrationTest (failed before the erosion was applied).
- Existing integration tests adapted to the band: helpers `nearUncovered`, `assertBlackBand`, `distanceToBlack`; blur edge test now uses 4 blurs and pixels just outside the band; the mask-file test now checks that the derived-mask hole has a black band (the block is sky with a mask file).
- Version/README not touched (task 08): erosion changes output visibly, so the version entry there must cover it. Band width is tuned on M8 in task 08.
- Compile warnings 0 before and after; full test green (31m45s).

## Task 08-docs-version-and-real-data-check
- version-history.yaml: new top entry 5.8.0 (minor); config-schema.txt regenerated by ConfigSchemaTest (only the version line changed). README mosaic section: removed the "Empty areas in enhance" limitation, added "Uncovered areas are black" and "Older stitched images" bullets (mask file `mosaic_coverage_<N>.fits`, 2 pixel band, derived fallback, log lines, delete astro-process/enhanced).
- Real-data run 2027-01-01 on E:/Astro/_testcases/2023-06-13 Mosaic M8 (mask derived from black pixels, log line present): deleted only that case's astro-process/enhanced, output and annotated files; `process --from-stacked --gallery E:/Astro/_tmp/gallery-test`; log E:/Astro/_tmp/m8-mask-run2.log; my java PID 27232 (first attempt PID 14604 killed, see below).
- Gotcha: with -Xmx24g the HDR array (about 7.5 GB) goes to disk-backed HugeFloatArray files; on the shared E: HDD (60 MB/s, other job running) the strided writes made the HDR solve (full-image corrections) take far over 20 minutes. With -Xmx32g it stays in RAM (22 GB working set) and the whole run (7 branches, annotate) took about 55 minutes.
- Result: annotate ran without errors, 7 branches written. Output e.g. astro-process/output/..._98x__RGB.jpg (7006x8412). Agent observation (NOT a confirmation): no M8 nebula visible; the image is mostly black-blue with strong colour gradients (blue at the edges, yellow/brown at lower left), one bright panel-sized square in the centre full of saturated stars, trailed stars in a black area left of it, and large black areas inside the footprint (probably the 6 unplaced panels plus uncovered areas). No concentric ellipses, and the outside of the footprint is black with a straight edge; the seam could not be judged. Overall the image is bad; the panels do not match (one panel far brighter than the rest), so the cause is probably the stitched input or HDR/stretch levels, not only the mask. Manual check pending the user, result: Failed by agent observation.
- Erosion width unchanged (2).
