## Task [01-mosaic-config-and-panel-stacks]

Add the top-level `mosaic` config section (`enabled` default false, `panels`, `onUnsolvedPanel`, `normalizeScale`, `matchBackground`, `outputScale`, `resampling`) and, when enabled, run calibrate, align and stack once per panel instead of merging everything into one stack. Panels come from the subdirectories of the lights directory or from the explicit `panels` list (same shape as a session); internally each panel is a single-session `Panel(name, sessions)`. Each panel writes to its own `astro-process/panels/<name>/{calibrated,aligned,stacked}` directory and per-panel stacks are kept as FITS. Invalid combinations (e.g. mosaic with sessions, outputScale out of range) fail early with a clear message. Projects without mosaic mode are untouched. Version history gets a new minor entry and the schema reference is regenerated.

### Implementation steps

- [x] Write failing tests: config parsing/defaults/validation, panel discovery (auto and explicit), per-panel stacks produced in separate directories, 3-frame panel stack, non-mosaic output unchanged
- [x] Add `MosaicConfig` (with `onUnsolvedPanel` and `matchBackground` enums) in `AstroProcess.kt`, field `mosaic` in `ProcessConfig`, validation, and extend `defaultAstroProcessConfigText`
- [x] Add the internal `Panel` model and panel discovery reusing `SessionConfig` and `findInputFrames`
- [x] Branch `processAstro` so calibrate/align/stack run per panel in panel directories with existing skip-if-exists and `dirty` handling; leave `core.image.stack.Stack` unchanged
- [x] Verify stacking with N=3 frames works; note the median/non-rejecting recommendation for mosaics if the default performs poorly
- [x] Add a minor entry at the top of `version-history.yaml`; run `ConfigSchemaTest` and commit the regenerated `config-schema.txt`

### Acceptance criteria

- [x] With `mosaic.enabled: false` (default) the existing integration tests produce identical output
- [x] With 3 panel subdirectories, three stacked FITS files exist under `astro-process/panels/<name>/stacked`
- [x] An explicit `mosaic.panels` list overrides auto-discovery and controls names and order
- [x] A panel with exactly 3 frames yields a valid stack without error
- [x] Invalid mosaic settings (outputScale <= 0 or > 1, mosaic combined with `sessions`) abort with a message naming the key
- [x] Defaults of all new keys match the specification

### Quality gates

- [x] `./gradlew test` passes
- [x] `./gradlew test --tests "*.ConfigSchemaTest"` passes with the regenerated schema committed
- [x] `./gradlew build` completes without new compiler warnings

## Task [02-stitch-panels-end-to-end]

Place per-panel stacks on one common canvas and produce a single stitched linear image that flows into enhance, annotate and output. A `PanelWcsResolver` obtains each panel's WCS (injectable; the fake resolver is used in tests), panel footprints are projected with `GnomonicProjection`, a pure `computeCanvas(footprints, scale)` yields canvas size, TAN reference point, median pixel scale, north-up orientation and offsets. Each panel is reprojected per canvas pixel (inverse TAN to sky, then panel WCS to panel pixel) with the configured Lanczos resampling, producing data plus a valid mask. `FeatherWeights` (distance transform of the valid mask) drives a weighted mean (`sum(w*v)` / `sum(w)`), zero coverage stays 0. The stitched image carries a TAN WCS (CRVAL, CRPIX, CD) so annotation lines up. A synthetic ground-truth test (large star/gradient image cut into overlapping panels with known WCS) is written first.

### Implementation steps

- [x] Write failing tests first: `computeCanvas`, reprojection (identity, integer and sub-pixel shift, rotation), `FeatherWeights`, synthetic ground-truth reconstruction (RMS and seam metric)
- [x] Add package `ch.obermuhlner.kimage.astro.mosaic`; implement `computeCanvas` and the `PanelWcsResolver` interface with a header-WCS implementation based on `WCSParser`/`WCSConverter` (linear TAN with CD matrix)
- [x] Expose the existing Lanczos3 kernel from `AlignStars` (currently private) for reuse by reprojection
- [x] Implement reprojection with valid mask, `FeatherWeights`, and weighted-mean accumulation
- [x] Hook the stitch stage into `processAstro` between stack and enhance so the stitched image and its WCS replace the single stack for later stages (check `StackedMetadata` propagation to annotate)
- [x] Add an integration test (2 to 3 synthetic panel directories, fake resolver) and verify annotation positions on the stitched output

### Acceptance criteria

- [x] Ground-truth test: stitched result matches the original within the agreed RMS tolerance and the seam metric is below threshold
- [x] `computeCanvas` returns correct size, offsets and pixel scale for known footprints and is north-up
- [x] Reprojection of identity and integer-shift cases reproduces the source exactly inside the valid area
- [x] Overlap pixels are a weighted mean with weights falling toward panel edges; no-data pixels have zero weight and zero coverage stays 0
- [x] The stitched image contains correct TAN WCS keywords and annotate/output stages run on it unchanged
- [x] An integration run with 3 panels produces one stitched image and the enhance and output stages execute on it

### Quality gates

- [x] `./gradlew test --tests "*mosaic*"` passes
- [x] `./gradlew test` passes with all existing tests green
- [x] `./gradlew build` completes without new compiler warnings

## Task [03-panel-placement-fallback-and-policy]

Make placement robust. The resolver tries, in order, the `PlateSolver` (`AstapPlateSolver` in production) with the RA/DEC header hint, then the WCS already present in the FITS header (flagged as lower confidence). A panel that cannot be placed is handled by `mosaic.onUnsolvedPanel`: `skip` logs a warning naming the panel and stitches the rest, `abort` stops with an error naming the panel and writes no stitched image. Tests use a fake solver; ASTAP is never run.

### Implementation steps

- [x] Write failing tests with a fake `PlateSolver`: solver success, solver failure with header WCS, failure with no coordinates under skip and under abort
- [x] Implement the solver-with-hint step reading RA/DEC from headers and pass search parameters to `PlateSolver.solve`
- [x] Implement the fallback chain and record placement source and confidence per panel
- [x] Implement the `Skip`/`Abort` policy with clear messages naming the panel

### Acceptance criteria

- [x] When the solver succeeds, its WCS is used and the solver receives the header RA/DEC as search hint
- [x] When the solver fails and the header has WCS, the panel is placed from the header and marked lower confidence
- [x] With policy `skip`, an unplaceable panel produces a warning containing its name and the mosaic contains the other panels
- [x] With policy `abort`, the run fails with an error containing the panel name and no stitched image exists
- [x] If all panels are unplaceable the run fails with a clear error under either policy

### Quality gates

- [x] `./gradlew test --tests "*mosaic*"` passes
- [x] `./gradlew test` passes

## Task [04-mosaic-incremental-rerun]

Make the mosaic resumable. An unchanged rerun does no panel work and no re-stitch; a panel with a missing or regenerated result is recomputed alone and marks the stitch stage and all later stages dirty so nothing is stale.

### Implementation steps

- [x] Write failing integration test in the style of `IncrementalRerunIntegrationTest`: unchanged rerun, one added frame, deleted panel stack
- [x] Propagate per-panel `dirty` into a mosaic-stage dirty flag, including a fingerprint of the panel set and mosaic settings
- [x] Skip the stitch when its output exists and is not dirty; keep per-panel stacks in their folders

### Acceptance criteria

- [x] An unchanged rerun reprocesses no panel and does not rewrite the stitched image
- [x] Adding a frame to one panel restacks only that panel and regenerates the stitched image and later stages
- [x] Deleting one panel's stacked output recomputes only that panel
- [x] Changing a mosaic setting (e.g. `matchBackground`) regenerates the stitch without restacking panels

### Quality gates

- [x] `./gradlew test --tests "*Incremental*" --tests "*mosaic*"` passes
- [x] `./gradlew test` passes

## Task [05-background-and-scale-matching]

Remove seams from changing sky conditions. `PanelMatching` solves a global least-squares fit over sampled, sigma-clipped (stars ignored) overlap pixels of per-panel gain (`normalizeScale`) and offset or plane (`matchBackground`: `none`, `offset`, `plane`), with one anchor panel fixed (closest to the canvas centre), reusing `PolynomialBackground` where suitable. Corrections are applied before blending on linear data.

### Implementation steps

- [x] Write failing tests: `PanelMatching` recovers known gain/offset/plane; companion ground-truth test where panels have gradient and scale errors, seams absent with matching and visible with `none`
- [x] Implement overlap sampling with `core.math` sigma clipping and the global least-squares solve with an anchor panel
- [x] Apply gain, offset and plane corrections before the weighted blend; honour `normalizeScale` and `matchBackground`
- [x] Add a reference-image test via `assertReferenceImage` and open the PNG to verify it visually

### Acceptance criteria

- [x] Known per-panel gain, offset and plane are recovered within tolerance by `PanelMatching`
- [x] With matching on, the seam metric of the ground-truth test is below threshold; with `none` and `normalizeScale: false` it is clearly above
- [x] `normalizeScale: false` leaves gain untouched while offset matching still works
- [x] A panel without overlap neighbours is left uncorrected without error
- [x] The reference image has been opened and visually confirmed seamless

### Quality gates

- [x] `./gradlew test --tests "*mosaic*"` passes
- [x] `./gradlew test` passes

## Task [06-memory-safe-output-scale]

Allow very large mosaics. The stitch runs in canvas row bands, loading only panels intersecting the band one at a time, accumulating with banded `FloatMatrix` or `HugeMultiDimensionalFloatArray`. `outputScale` is applied by choosing the canvas pixel scale directly (not by resizing a full canvas), and the WCS is adjusted accordingly. An up-front canvas size check fails with a clear error when the canvas cannot fit.

### Implementation steps

- [x] Write failing tests: banded result equals non-banded result; outputScale 0.5 halves width and height; oversize canvas error
- [x] Refactor accumulation into row bands with per-band panel loading
- [x] Apply `outputScale` in `computeCanvas` and in the written WCS; verify annotation alignment at 0.5
- [x] Add the up-front canvas size check

### Acceptance criteria

- [x] Banded stitching is pixel-identical (within float tolerance) to unbanded stitching
- [x] With `outputScale: 0.5` the stitched image has half the width and height of the full-size canvas and annotation labels still line up with stars
- [x] A canvas too large for available memory fails before processing with an error naming the size and the remedy
- [x] Peak memory is bounded by band size and one panel, shown by a test that stitches under a restricted heap

### Quality gates

- [x] `./gradlew test --tests "*mosaic*"` passes
- [x] `./gradlew test` passes

## Task [07-mosaic-report]

Write a mosaic report in the style of `AlignReport` listing, per panel, placement source and confidence, canvas offset, pixel scale, and overlap residual after matching, plus warnings for skipped panels.

### Implementation steps

- [x] Write failing test asserting report content for a fake-resolver mosaic including a header-placed and a skipped panel
- [x] Collect placement and matching metrics during the stitch stage
- [x] Write the report next to the other reports and print a short summary

### Acceptance criteria

- [x] The report lists every panel with name, placement source, offset and pixel scale
- [x] Header-only placement is labelled lower confidence
- [x] Overlap residuals are reported per panel pair or per panel after matching
- [x] Skipped panels appear with their reason

### Quality gates

- [x] `./gradlew test --tests "*mosaic*"` passes
- [x] `./gradlew test` passes

## Task [08-mosaic-documentation-and-finish]

Document and close out. README gets the `mosaic` section with every key, default and examples; `IMPROVEMENTS.md` section 10.6 and `TODO.md` section 3.1 no longer list mosaic building as unrealized; the version entry and README example versions are consistent; manual validation on the M8 dataset is done.

### Implementation steps

- [x] Write/extend the doc test (`AstroProcessDocTest` style) so it fails until all mosaic keys are documented
- [x] Update `README.md` with settings, defaults, workflow, and the 3-frame stacking recommendation
- [x] Update `IMPROVEMENTS.md` 10.6 and `TODO.md` 3.1
- [x] Verify the version-history entry and committed `config-schema.txt` are final
- [ ] ~~Manually stitch the 40-panel M8 dataset with outputs on E: and compare visually with the reference result~~ *(skipped: no M8 panel dataset found on E:)*

### Acceptance criteria

- [x] Every new `mosaic` key is described in the README with default and an example
- [x] The doc test passes and fails if a key is undocumented
- [x] `IMPROVEMENTS.md` and `TODO.md` no longer list mosaic building as an unrealized item
- [x] `ConfigSchemaTest` passes with no pending schema change
- [ ] ~~The M8 manual run completes without out-of-memory failure and looks seamless with working annotation~~ *(skipped: no M8 panel dataset found on E:)*

### Quality gates

- [x] `./gradlew test` passes with all tests green
- [x] `./gradlew build` succeeds
