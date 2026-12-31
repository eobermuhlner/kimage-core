
## 01-mosaic-config-and-panel-stacks
- `MosaicConfig`, `OnUnsolvedPanel` (Skip/Abort), `MatchBackground` (None/Offset/Plane) in AstroProcess.kt; `ProcessConfig.mosaic`. resampling default is `Resampling.Lanczos3` (the existing enum has no plain Lanczos).
- `astro/mosaic/Panels.kt`: `Panel(name, sessions)`, `findPanels`, `panelDirectory`, `panelConfig`, `requireMosaicConfig`. Auto-discovery = subdirs of format.inputDirectory with frames, sorted; explicit panels validated via `findInputFrames`.
- `AstroProcess.processAstroSteps` branches to `processMosaicPanels()` when enabled: one nested `AstroProcess` per panel (config copy with panel output dirs, `format.outputImageExtension="fits"`, `align.referenceFile=null`, single session) with `internal stopAfterStack=true` and `panelDirectory` (reference.wcs goes there). After the panels it returns: no stitch/enhance yet (task 02).
- Per-panel stacks: `astro-process/panels/<name>/stacked/<panel>_<first>_stacked_N.fits` plus `_stacked-max_` and stacked metadata json (contains WCS if plate solved).
- Frame names inside a panel are prefixed `<panel>_`. Calibration masters are searched in the panel dir, then parents (searchParentDirectories).
- 3-frame panels work with Median and Average (tested); no change to Stack.
- Version 5.7.0 added; config-schema.txt regenerated. No defaultAstroProcessConfigText exists anymore, README not yet updated (task 08).
- Tests: `src/test/kotlin/.../astro/mosaic/MosaicPanelsTest.kt`.

## 02-stitch-panels-end-to-end
- New files in `astro/mosaic/`: `TanWcs.kt` (TanWcs data class, pixelToSky/skyToPixel via GnomonicProjection, toMap/fromMap; kimage pixel frame, y down, 0-based), `MosaicCanvas.kt` (`PanelFootprint`, `MosaicCanvas`, `computeCanvas(footprints, outputScale)`; CD = diag(-s,-s); 0.05 px tolerance on size), `Reproject.kt` (`reprojectPanel`, `ReprojectedPanel`, `featherWeights` 3-4 chamfer), `Stitch.kt` (`StitchPanel`, `stitchPanels`, `StitchedMosaic`, `PanelWcsResolver`, `HeaderPanelWcsResolver`, `writeFitsWithWcs`, `readFitsWcs`).
- `lanczos3Weight` and `catmullRomWeight` in AlignStars.kt are now `internal`.
- `AstroProcess`: `internal var panelWcsResolver` (inject fakes), `stitchMosaic(panels)` runs after the per-panel stacks, writes `<stack.stackedOutputDirectory>/mosaic_stacked_<N>.fits` (WCS in header) + metadata json, then `enhanceStackedImage(..., dirty=true)`. `process --from-stacked` therefore works on the mosaic.
- Unplaceable panels are skipped with a warning; all unplaceable is an error. `onUnsolvedPanel` policy (abort) is NOT implemented yet (task 03). Resolver currently only returns a TanWcs (no source/confidence; task 03 should extend the interface).
- Stitch always reruns (dirty=true), no incremental logic (task 04). Not banded, whole canvas in float arrays (task 06). No background/scale matching (task 05).
- Existing `MosaicPanelsTest.run` injects a constant-WCS resolver so panels tests still pass.
- Resampling Bilinear weight added locally in Reproject.kt (AlignStars has no kernel for it).
- Tests: `MosaicStitchTest` (canvas, reprojection, feather, weighted mean, ground truth 2x2 incl. rotated panel), `MosaicStitchIntegrationTest` (3 panels, fake resolver, star positions via output WCS). No reference image created in this task.

## 03-panel-placement-fallback-and-policy
- New `astro/mosaic/Placement.kt`: `PanelPlacement(wcs, source, confidence)`, `PlacementSource` (PlateSolver, Header), `PlacementConfidence` (Normal, Lower), `PanelWcsResolver.resolve` now returns `PanelPlacement?` (was `TanWcs?`; existing test fakes updated). Resolvers: `MetadataPanelWcsResolver` (solve stored in panel metadata), `SolverPanelWcsResolver(solver, workingDirectory, searchRadius)`, `HeaderPanelWcsResolver` (Header/Lower), `FallbackPanelWcsResolver`. `HeaderPanelWcsResolver` moved out of Stitch.kt.
- RA/DEC hint: `readRaDecHint(file)` reads FITS `RA`/`DEC` (degrees) or `OBJCTRA`/`OBJCTDEC` (sexagesimal, RA hours); tried on the stacked file, then the first FITS light frame of the panel sessions. Solver exceptions or incomplete maps count as failure.
- `AstroProcess.panelWcsResolver` is now nullable (`null` = default chain Metadata, Solver if `platesolve.enabled`, Header); tests inject fakes.
- `stitchMosaic` policy: Skip warns per unplaced panel and stitches the rest; Abort throws IllegalStateException naming the panels; all unplaced throws under both. In both failure cases old `mosaic_stacked_*` files are deleted first so no stitched image remains.
- Lower-confidence (header) placement logs a warning; placement source/confidence is only logged, not yet stored for the report (task 07 can collect `PanelPlacement` in `stitchMosaic`'s `Placed`).
- No version change: config keys unchanged and 5.7.0 (uncommitted) already announces onUnsolvedPanel.
- Tests: `MosaicPlacementTest`. Full `./gradlew test` takes about 12 min.

## 04-mosaic-incremental-rerun
- `mosaicFingerprint(panels, mosaicConfig)` in `astro/mosaic/Stitch.kt`: text of mosaic settings plus per panel name, stacked file name/size/mtime and placement WCS. Stored as `<stack.stackedOutputDirectory>/mosaic-settings.txt`.
- `AstroProcess.stitchMosaic`: if `mosaic_stacked_*.fits` + its metadata exist and the fingerprint matches, the stitch is skipped; stitched FITS is read and `enhanceStackedImage(..., dirty=false)` runs with metadata wcs/tokens. Otherwise old files are deleted, stitch runs, `markEnhancedOutdated()`, fingerprint written, enhance with dirty=true.
- `stackedPanelFile` now picks the newest `_stacked_` fits by lastModified (was min by name, which kept the old stack after a frame was added).
- Per-panel dirty needs no extra flag: a regenerated panel stack changes mtime/name and therefore the fingerprint.
- The output stage rewrites output files on every run (existing behaviour, also non-mosaic); only panels and stitched image are guaranteed untouched. Panel reports/metadata json are also rewritten each run, as for normal projects.
- Test: `MosaicIncrementalRerunIntegrationTest` (unchanged, added frame, deleted panel stack, matchBackground change). No version change (no config change). Full `./gradlew build` takes ~17 min; use run_in_background with a long timeout.

## 05-background-and-scale-matching
- New `astro/mosaic/PanelMatching.kt`: `MatchPanel` (one channel on the canvas rect + valid mask), `PanelCorrection(gain, offset, planeX, planeY)` with `apply(value, x, y, canvasW, canvasH)`, `planeCoordinates`, `PanelMatching(corrections, anchor, residuals)` (per-panel overlap RMS after matching, NaN without neighbours: usable for the report in task 07), `matchPanels(panels, w, h, normalizeScale, matchBackground)`.
- Fit: linear least squares on sampled overlaps (max 4000 samples per pair, regular grid), unknowns gain-1/offset/planeX/planeY per non-anchor panel, anchor = rect centre closest to canvas centre, tiny ridge keeps unconnected panels at identity. Stars removed by `core.math` `sigmaClip` on the pairwise differences (kappa 2.5) and again on the residuals after a first solve.
- Corrections are per channel (separate gain/offset/plane per channel); reprojected panels are all held in memory at once for matching (task 06 banding must rethink this, e.g. estimate corrections on a coarse pass).
- `stitchPanels(..., normalizeScale = false, matchBackground = None)` got the two parameters with off defaults (so existing tests are unchanged); `AstroProcess.stitchMosaic` passes the config values. The incremental fingerprint already contains the mosaic config.
- `StitchedMosaic` does not yet expose the matching result (residuals/corrections) for the report.
- Tests: `MosaicMatchingTest` (recovery, normalizeScale false, no overlap, ground truth seams with/without matching, reference image `test-results/ch.obermuhlner.kimage.astro.mosaic.MosaicMatchingTest/reference image of a matched mosaic is seamless/matched.png`, visually checked). No version/config change.

## 06-memory-safe-output-scale
- `stitchPanels` (Stitch.kt) now blends in row bands: new params `bandHeight` (default about `DEFAULT_BAND_PIXELS` = 1M pixels per band), `featherWidth` (default `DEFAULT_FEATHER_WIDTH` = 128) and `availableMemory` (default `Runtime.maxMemory()`). Only panels whose canvas rectangle touches the band are loaded, one at a time; output `FloatMatrix` per channel is filled band by band.
- Feather weights are now capped at `featherWidth` pixels (`featherWeights(..., limit)`); this makes banded and unbanded results identical (bands are reprojected with a margin of `featherWidth + 2` rows). Visible change: weights are flat further than 128 px from a panel edge (mosaic is unreleased in 5.7.0, no version change).
- `reprojectPanel(..., rows: IntRange?)` clips to canvas rows; new `canvasRectangle(panelW, panelH, wcs, canvas)` gives the canvas rectangle of a panel without loading it.
- Matching (task 05) runs as a pre-pass on a reduced canvas (longer side at most 2000 px, `computeCanvas(footprints, outputScale * factor)`), all reprojected panels of that small canvas are in memory; corrections (gain/offset/plane with normalized plane coordinates) are applied on the real canvas.
- `outputScale` was already applied in `computeCanvas` (pixel scale divided by it); no full-size canvas is ever built. The WCS written is the canvas WCS, verified at 0.5 by `MosaicStitchIntegrationTest` (star positions).
- `checkCanvasFits(canvas, availableMemory)`: up-front, assumes 3 channels, 4 B each, x2 for the enhance copy, plus 1 B coverage; needs <= 80% of max heap; message names size, memory and `mosaic.outputScale` / `-Xmx`.
- `writeFitsWithWcs` still copies the full image into float arrays (not banded).
- Tests: `MosaicBandedStitchTest` (banded == whole, outputScale 0.5, oversize error, load count), `MosaicStitchMemoryTest` (child JVM with -Xmx90m runs `MosaicStitchHeapMain`; it failed with the old unbanded code), output scale test in `MosaicStitchIntegrationTest`.

## 07-mosaic-report
- New `astro/mosaic/MosaicReport.kt`: `MosaicReportRow(panel, status placed|skipped, source, confidence, offsetX/Y, pixelScale arcsec, residual, reason)`, `writeMosaicReport`/`readMosaicReport` (TSV like AlignReport), `logMosaicReport` (summary + warnings for lower confidence and skipped panels).
- Report file: `<stack.stackedOutputDirectory>/mosaic-report.tsv`, written in `AstroProcess.stitchMosaic` after a stitch; rows in panel order, skipped panels with a reason.
- `StitchedMosaic.panelResiduals` (new, by panel name): overlap RMS after matching averaged over channels, absent without neighbours or when matching is off (`normalizeScale=false` and `matchBackground=none`). Residual is in pixel value units.
- On an unchanged rerun the stitch is reused and the report is not rewritten.
- Test: `MosaicReportTest`. No config change, no version change. Full `./gradlew test` ~15 min.

## 08-mosaic-documentation-and-finish
- README: new `### Mosaic Configuration` (before Calibration Configuration) with reference yaml, examples, workflow, 3-frame recommendation; `mosaic:` added to the top-level reference. IMPROVEMENTS.md 10.6 and priority row marked done; TODO.md 3.1 marked done.
- New doc test `src/test/kotlin/.../astro/process/MosaicReadmeTest.kt`: reflects on `MosaicConfig` fields, checks README defaults, examples parse, TODO/IMPROVEMENTS. First yaml block under the heading must be the reference starting with `mosaic:`.
- No version change (5.7.0 already final, ConfigSchemaTest green). Workflows unchanged.
- M8 manual run NOT done: E:/Astro has only single-night M8 directories (48/59/73 frames), no 40-panel M8 mosaic dataset.
- Full `./gradlew build` passed (14m, no warnings). Uncommitted: all mosaic work is still uncommitted in the worktree.
