## Task [01-mask-saved-filled-and-restored-black]

Tracer bullet through the whole mosaic path. The stitcher saves a coverage mask next to the stitched image. The enhance stage loads it, fills the uncovered area with smooth sky before the enhance steps, runs the steps unchanged, and sets the uncovered area back to exactly black before output and annotation. This works for a fresh stitch, for the reuse of an unchanged stitched image and for `process --from-stacked`. Statistics steps are not yet mask-aware, geometry steps are handled in a later task. Non-mosaic runs have no mask and are unchanged.

Rules fixed here for all later tasks: (1) the fill happens before the first step and the restore after the last step, so images captured inside the chain (sources for `addToHighDynamicRange`, source registry) stay filled and only the final result is restored; (2) the restore uses the mask without erosion (erosion width is a constant that is 0 until task 07); (3) stacked metadata without the mask field means `mask = null`, i.e. the old behaviour, until task 03 adds the derived fallback.

The mask file must not start with `mosaic_stacked_` (the stitch and `--from-stacked` select files by that prefix). It is named in a new optional field of the stacked metadata, which old metadata files simply lack.

### Implementation steps

- [x] Write a failing unit test for a core `fillUncovered(image, mask)` (covered pixels unchanged, no step at the border, large hole fades towards the covered median, all-covered and all-empty inputs) and a test for `applyMask(image, mask)` (uncovered pixels exactly 0 in every channel)
- [x] Implement `fillUncovered` (push-pull on downsampled copies) and `applyMask` in `core`
- [x] Write a failing integration test: a synthetic mosaic with a hole and a rotated footprint is stitched, the output pixels outside the covered area are exactly 0, and the mask file exists
- [x] Expose the stitcher's coverage as a mask on the stitched result, and write it as a FITS file with a name outside the `mosaic_stacked_` prefix; add the optional mask file name to the stacked metadata (old files still readable); delete the mask together with the old stitched files before a new stitch
- [x] Load the mask in the fresh-stitch path, the reuse path and `processAstroFromStacked`, pass it to the enhance stage as an optional parameter, fill before the first step and apply the mask after the last step (before output and annotation)
- [x] Write failing tests that `--from-stacked` and the unchanged-rerun reuse give the same output as the fresh run and log that the mask was loaded
- [x] Write a failing test that a rerun with unchanged panels reuses the stitched image and the mask (mask file modification time unchanged, no stitching log line)
- [x] Write a test with annotate enabled on a synthetic mosaic that runs without errors and writes the annotated image
- [x] Add a `MosaicCanvasMemoryGuardTest`-style test that the canvas guard accounts for the mask (1 byte per pixel) and the fill, and extend `checkCanvasFits` if it does not
- [x] Check that a non-mosaic run passes `null` and takes no new code path

### Acceptance criteria

- [x] After a mosaic run every pixel outside the footprint and inside a hole is exactly 0 in the written output and in the annotated image *(verified for the written output; the annotated image is only checked to be written, the annotate stage receives the restored image and decorations are drawn on top)*
- [x] The mask file is written next to the stitched image, is not matched by the `mosaic_stacked_` selection, and is replaced when the mosaic is stitched again
- [x] `process --from-stacked` and the unchanged-rerun reuse produce output identical to the fresh run, and the log says the mask was loaded
- [x] Covered pixels are not changed by the fill and restore, apart from the enhance steps themselves (verified with an empty enhance chain: output equals stitched image)
- [x] A non-mosaic run produces output identical to before (existing reference images pass)
- [x] An old stacked metadata file without the new field can still be read, and is enhanced with `mask = null` (old behaviour)
- [x] On rerun with unchanged panels the mask file is not rewritten and the stitching is not repeated
- [x] The canvas guard rejects a canvas that no longer fits once the mask and fill are counted, and accepts one that fits

### Quality gates

- [x] `./gradlew test --tests "*Mosaic*" --tests "*FillUncovered*" --tests "*ApplyMask*"` passes (new tests are named so that these patterns match)
- [x] `./gradlew test` passes with no regression (run one Gradle task at a time, temp dir on `E:/Astro/_tmp`)
- [x] `./gradlew compileKotlin compileTestKotlin` reports no more warnings than before the task (record the count first)

## Task [02-geometry-steps-keep-mask-aligned]

Depends on: 01. Crop, rotate (90-degree steps and free angles) and scale transform the mask together with the image, so the black area stays exactly where the data ends no matter where these steps sit in the chain, including inside sub-chains that run the same step loop.

### Implementation steps

- [x] Write a failing integration test: a mosaic with a hole and an enhance chain of crop, rotate 90, rotate with a free angle and scale (each in its own test) must produce a black area that matches the transformed data area, with no black pixels inside the data and no data pixels outside
- [x] Add mask-aware handling to the Crop, Rotate and Scale branches of the step loop; keep the mask binary after resampling (threshold at 0.5, nearest neighbour for scale)
- [x] Make the step loop carry the current mask from step to step and hand it to sub-chains, so that a step that returns a different geometry cannot leave a stale mask
- [x] Write a guard test that fails if a step changes the image size and the mask size differs afterwards

### Acceptance criteria

- [x] After Crop the uncovered area in the output is exactly the cropped part of the original uncovered area
- [x] After Rotate (90, 180, 270 and a free angle) and Scale (up and down) the black area matches the transformed data area within one pixel at the boundary
- [x] The mask has the same size as the image after every step in the chain
- [x] A chain without a geometry step is unchanged compared to task 01
- [x] Non-mosaic runs are unchanged

### Quality gates

- [x] `./gradlew test --tests "*Mosaic*" --tests "*FromStacked*"` passes
- [x] `./gradlew test` passes with no regression
- [x] `./gradlew compileKotlin compileTestKotlin` reports no more warnings than before the task (record the count first)

## Task [03-derived-mask-for-old-stitched-images]

Depends on: 01. A stitched image without a mask file (stitched by an earlier version, or a user-supplied `--from-stacked` image) still works: the mask is derived from pixels that are exactly 0 in all channels, and the log says so. When a mask file exists it is always used, so a few real black pixels inside the footprint are kept as sky.

### Implementation steps

- [x] Write failing tests: a stitched FITS without a mask file and without the metadata field is enhanced with `--from-stacked` and has black outside the footprint; the log contains the derived-mask message
- [x] Write a failing test with a mask file present and a few exactly black pixels inside the footprint: those pixels are not holes (the fill does not touch them)
- [x] Implement derivation of the mask from the image, and the rule: file named in the metadata and present, then use it; otherwise derive and log
- [x] Test that a metadata file naming a mask file that no longer exists falls back to deriving and logs a warning

### Acceptance criteria

- [x] Without a mask file the area that is 0 in all channels is treated as uncovered, and the output is black there
- [x] The log contains `The coverage mask was derived from black pixels` exactly once when the mask was derived, and `The coverage mask was loaded from` when it came from a file
- [x] With a mask file, real black pixels inside the footprint are not treated as uncovered
- [x] A missing mask file named in metadata does not crash the run
- [x] A non-mosaic run does not derive any mask

### Quality gates

- [x] `./gradlew test --tests "*Mosaic*"` passes
- [x] `./gradlew test` passes with no regression
- [x] `./gradlew compileKotlin compileTestKotlin` reports no more warnings than before the task (record the count first)

## Task [04-stretches-ignore-uncovered-area]

Depends on: 01, 02. The stretch steps measure only covered pixels: AutoStretch, LinearPercentile, TargetStretch, Sigmoid and GHS (and ArcSinh if it measures the image). With a large empty area the parameters equal those of the sky alone. This removes the main cause of the unusable M8 output. The mask is passed as an optional parameter, `null` keeps the current behaviour.

### Implementation steps

- [x] For each step, write a failing test: an image with a smooth sky and a large empty area gives the same stretch parameters (or the same output on covered pixels) as the sky alone, and differs from the old behaviour
- [x] Add an optional mask to the sampling in `Image.sampleValues` (and the percentile and histogram helpers the steps use) so that uncovered pixels are not sampled
- [x] Pass the current mask from the step loop into AutoStretch, LinearPercentile (including the `measure` region), TargetStretch, Sigmoid and GHS
- [x] Verify that a run with `mask = null` gives bit-identical results to before for all five steps (existing reference images)

### Acceptance criteria

- [x] For each of the five steps the stretch measured on a masked image equals the stretch measured on the sky alone, independent of the size of the empty area
- [x] Non-mosaic reference images are bit-identical
- [x] A mosaic whose uncovered area is 60% of the canvas still gets a median background within 1% of the target background after AutoStretch
- [x] The sampling cap (`STATISTICS_MAX_SAMPLES`) and memory use are unchanged for masked images

### Quality gates

- [x] `./gradlew test --tests "*Stretch*" --tests "*SampleValues*"` passes
- [x] `./gradlew test` passes with no regression
- [x] `./gradlew compileKotlin compileTestKotlin` reports no more warnings than before the task (record the count first)

## Task [05-background-and-whitebalance-ignore-uncovered-area]

Depends on: 01, 02. Background removal (both `Interpolate` and `Polynomial`) fits its model only from covered pixels, and the white balance types that measure the image (`Global`, `Local`, `Stars`; `Catalog` if it samples background) ignore uncovered pixels. The corrected sky is flat and neutral, with no tint or gradient pulled in by the empty area.

### Implementation steps

- [x] Write failing tests: a synthetic smooth-gradient sky with a large empty area is flattened to the same result as the sky alone for `Interpolate` and for `Polynomial`; a colour-cast sky with an empty area is balanced to the same gains as the sky alone for each white balance type
- [x] Exclude uncovered pixels from the fix-point selection, sample grid and median measurement of both background methods
- [x] Exclude uncovered pixels from the statistics of the white balance types and pass the mask from the step loop
- [x] Verify `mask = null` leaves results bit-identical for all variants

### Acceptance criteria

- [x] Background removal on a masked gradient sky leaves residual gradient within the same tolerance as the sky alone, for both methods
- [x] No fit point or sample lies in the uncovered area
- [x] White balance gains on a masked image equal the gains on the sky alone for each measuring type
- [x] Non-mosaic reference images are bit-identical

### Quality gates

- [x] `./gradlew test --tests "*Background*" --tests "*Interpolate*" --tests "*Whitebalance*" --tests "*ColorCorrection*"` passes
- [x] `./gradlew test` passes with no regression
- [x] `./gradlew compileKotlin compileTestKotlin` reports no more warnings than before the task (record the count first)

## Task [06-hdr-ignores-uncovered-area]

Depends on: 01, 02. The high dynamic range chain and combination (the calibration chain and `combineHighDynamicRange`) measure and blend only covered pixels, and the per-exposure images and the HDR result keep the mask aligned. With the real 8-exposure HDR chain on the mosaic the result is black in the uncovered area.

### Implementation steps

- [x] Write a failing test: a mosaic with a hole and an HDR chain of at least two exposures gives the same combination weights and covered pixels as the sky alone, and black in the uncovered area
- [x] Pass the mask into the HDR calibration chain and the combination, and into the disk-backed array path when the array is large
- [x] Following the rule of task 01, images captured for `addToHighDynamicRange` stay filled, and the HDR result is restored at the end; add a test that the HDR output is black in the uncovered area

### Acceptance criteria

- [x] The HDR combination on a masked image equals the combination of the sky alone on covered pixels
- [x] Uncovered pixels in the HDR output are exactly 0
- [x] The canvas guard test for an HDR chain with several exposures counts the mask and still rejects an HDR canvas that does not fit
- [x] Non-mosaic reference images are bit-identical

### Quality gates

- [x] `./gradlew test --tests "*Hdr*" --tests "*Mosaic*"` passes
- [x] `./gradlew test` passes with no regression
- [x] `./gradlew compileKotlin compileTestKotlin` reports no more warnings than before the task (record the count first)

## Task [07-clean-edge-without-halo]

Depends on: 01, 02, 04, 05. The edge between covered and black area is clean after spatial filters and star steps: no dark halo, no bright ringing and no visible seam. A small erosion of the mask hides the interpolation edge of the stitched panels. The width is a named constant, tuned on the real M8 image in the final task.

### Implementation steps

- [x] Write failing tests: an image with a hole and a smooth sky through Blur, Sharpen, UnsharpMask, ReduceNoise, TGVDenoise and Deconvolve; covered pixels next to the hole differ from the same sky without a hole by no more than ordinary filter differences
- [x] Write a failing test for the erosion helper (binary result, width exact, empty and full masks)
- [x] Introduce the constant `COVERAGE_EDGE_ERODE_PIXELS` (0 until now, 2 here), update the earlier tests that assumed no erosion (tasks 01 and 02), and apply the erosion to the mask used for the final restore, and add a test that the seam between the black area and the data does not contain bright or dark one-pixel rims
- [x] Verify that ExtractStars and RemoveStars do not find stars in the filled area

### Acceptance criteria

- [x] For each of the listed filters, the maximum deviation next to the hole from the hole-free reference stays by at most 0.01 (pixel values 0 to 1) at distances of 3 pixels or more from the hole, and by at most 0.03 within 3 pixels
- [x] The eroded mask is binary and the black band at the edge has exactly the width of the named constant `COVERAGE_EDGE_ERODE_PIXELS` (initial value 2)
- [x] The seam is measured as: the mean of covered pixels within 2 pixels of the black area differs from the mean of the covered pixels 5 to 10 pixels away by no more than 0.02
- [x] No stars are detected in the filled area
- [x] Non-mosaic runs are unchanged

### Quality gates

- [x] `./gradlew test --tests "*Mosaic*" --tests "*Erode*" --tests "*FillUncovered*"` passes
- [x] `./gradlew test` passes with no regression
- [x] `./gradlew compileKotlin compileTestKotlin` reports no more warnings than before the task (record the count first)

## Task [08-docs-version-and-real-data-check]

Depends on: 01 to 07. The feature is documented, versioned and verified on the real data. The mosaic section of the README describes the black areas, the mask file and the derived fallback. The unreleased version entry gets a one-sentence note. The real 40-panel M8 mosaic is re-enhanced with `--from-stacked` at scale 0.35 and the user confirms the image.

### Implementation steps

- [x] Add a new entry on top of `version-history.yaml` (5.8.0; the committed 5.7.0 entry is not edited, per `CLAUDE.md`), minor bump because the mosaic output is visibly different; one sentence for the user: what changed and that no restitch is needed
- [x] Let `ConfigSchemaTest` rewrite `config-schema.txt` for the new version and commit it
- [x] Update the mosaic section of `README.md`: black uncovered areas, the mask file and its name, the derived fallback for older stitched images, the log lines
- [x] Run the real M8 mosaic with `--from-stacked` (scale 0.35, temp on `E:/Astro/_tmp`, output under `E:` and gallery under `E:/Astro/_tmp`); record only your own process id and do not stop other java processes
- [x] Open the output and show it to the user; record the date and result in the implementation notes
- [ ] ~~Tune the erosion width if the seam is visible, update the constant and its test~~ *(skipped: the image is dominated by other defects, the seam cannot be judged; no change)*

### Acceptance criteria

- [ ] ~~(Manual check by the user) On the real M8 output the nebula is visible, there are no concentric ellipses, and the area outside the footprint and the holes are black (confirmed by the user)~~ *(pending the user; agent observation 2027-01-01: NOT satisfied, nebula not visible, see implementation notes)*
- [x] `README.md` describes the behaviour and `MosaicReadmeTest` / `AstroProcessDocTest` pass
- [x] `version-history.yaml` has the new top entry, `config-schema.txt` was regenerated for it with identical keys, types and defaults, and `ConfigSchemaTest` passes
- [x] The implementation notes record the date and outcome of the manual check
- [x] The annotate stage runs on the real mosaic output without errors (the automated annotate test is in task 01)

### Quality gates

- [x] `./gradlew test --tests "*ConfigSchemaTest" --tests "*MosaicReadmeTest" --tests "*AstroProcessDocTest"` passes
- [x] `./gradlew test` passes with no regression
- [x] `./gradlew compileKotlin compileTestKotlin` reports no more warnings than before the task (record the count first)
