# Mosaic Stitching

## Problem Statement

An astrophotographer who photographs a target larger than one field of view captures several overlapping panels, each from a slightly different region of the sky. Today the processing tool can only merge frames of the same field into one stack. To get a mosaic, the user has to process every panel separately, stitch the results in another program, and then come back to apply enhancement, annotation and output. This is tedious for a mosaic with dozens of panels. It breaks the resumable, single-command workflow, and it loses the sky coordinate information that annotation needs.

## Solution

The user declares that a project is a mosaic. Each panel (a directory of light frames) is then calibrated, aligned and stacked on its own, in a single run of the processing command. The tool determines where each stacked panel lies on the sky, places all panels on one common canvas, and blends the overlapping edges smoothly into one large linear image. Enhancement, annotation and output then run on that stitched image exactly as for a normal project. Panels that are already finished are not recomputed on a rerun. Very large mosaics can be written at reduced size so the machine does not run out of memory. The result keeps its sky coordinates, so annotation works.

## User Stories

1. As an astrophotographer, I want to process all panels of a mosaic in one run, so that I do not have to run and manage a separate project per panel.
2. As an astrophotographer, I want to switch a project to mosaic mode with one setting, so that the existing configuration keeps working otherwise.
3. As an astrophotographer, I want each panel to be calibrated with its own or shared calibration frames, so that panels shot on different nights are corrected properly.
4. As an astrophotographer, I want each panel to be aligned and stacked independently, so that panels covering different sky fields are never mixed into one stack.
5. As an astrophotographer, I want panels to be discovered automatically from the subdirectories of the lights directory, so that I need minimal configuration for a grid of 40 panels.
6. As an astrophotographer, I want to be able to list panels explicitly with their directories, so that I can control names, order and which directories are used.
7. As an astrophotographer, I want the tool to find the position of each panel by plate solving, so that I do not need to enter offsets manually.
8. As an astrophotographer, I want the tool to use the coordinates in the frame headers as a hint for plate solving, so that solving is fast and reliable.
9. As an astrophotographer, I want the tool to use sky coordinates already present in the frame headers when plate solving is unavailable or fails, so that panels from the ASIAIR still stitch.
10. As an astrophotographer, I want a clear warning naming a panel that cannot be placed, so that I know which panel is missing from the result.
11. As an astrophotographer, I want to choose whether an unplaceable panel is skipped or aborts the run, so that I can decide between a partial result and strict correctness.
12. As an astrophotographer, I want all panels projected onto one common flat sky projection, so that the stitched image is geometrically consistent.
13. As an astrophotographer, I want high-quality resampling of panels onto the canvas, so that stars stay sharp.
14. As an astrophotographer, I want overlapping areas blended with a smooth feathered weighting toward panel edges, so that no hard seams are visible.
15. As an astrophotographer, I want blending to happen on linear data before any stretch, so that the later stretch treats the mosaic as one image.
16. As an astrophotographer, I want differences in brightness level and gradient between panels to be matched in the overlaps, so that seams caused by changing sky conditions disappear.
17. As an astrophotographer, I want brightness scale differences between panels to be normalized, so that panels shot in different transparency do not show steps.
18. As an astrophotographer, I want to be able to switch background matching off, so that I can compare or avoid unwanted correction.
19. As an astrophotographer, I want the mosaic to be processable with a very large canvas without running out of memory, so that a 40 panel mosaic works on my machine.
20. As an astrophotographer, I want an output scale setting to downsample the stitched image, so that I can get a manageable file or a quick preview.
21. As an astrophotographer, I want the stitched image to carry correct sky coordinates, so that annotation, grids and object labels line up.
22. As an astrophotographer, I want enhancement, annotation and output stages to work unchanged on the stitched image, so that I reuse my existing workflow.
23. As an astrophotographer, I want a rerun to only redo panels whose results are missing, so that adding or fixing one panel does not cost hours.
24. As an astrophotographer, I want changing a panel to cause the stitch and later stages to be recomputed, so that results are never stale.
25. As an astrophotographer, I want panels with only three frames to be stacked sensibly, so that quick mosaics with few frames per panel work.
26. As an astrophotographer, I want a report showing where each panel was placed and how well the overlaps match, so that I can judge the quality of the stitch.
27. As an astrophotographer, I want the unstitched per-panel stacks kept in their own folders, so that I can inspect or reuse them.
28. As an astrophotographer, I want a clear error if mosaic mode is combined with settings that make no sense, so that I fix the configuration early.
29. As an astrophotographer, I want the mosaic setting documented with examples, so that I can configure it without reading code.
30. As an existing user, I want projects without mosaic mode to behave exactly as before, so that upgrading does not change my results.
31. As a maintainer, I want the placement step to be replaceable in tests, so that stitching can be verified without running external software.
32. As a maintainer, I want the stitch verified against a synthetic image with known truth, so that regressions in geometry or blending are caught.
33. As a future user, I want the design to allow several nights per panel later, so that today's choices do not block that.

## User Acceptance Tests

1. Given a project with 3 panel directories of overlapping light frames and mosaic mode enabled, when the process command runs once, then one stitched image covering all panels is produced and the enhancement and output stages run on it.
2. Given the same project, when the user opens the stitched image, then no hard seams are visible at panel boundaries and star shapes in overlaps are not doubled.
3. Given panels with artificially different background gradient and brightness, when stitched with background matching on, then the seams are visibly absent; and when background matching is off, the differences are visible.
4. Given a large image cut into overlapping panels with known positions, when stitched, then the result matches the original within a small tolerance.
5. Given a finished mosaic run, when one panel directory gets an additional frame and the command is rerun, then only that panel is restacked and the stitched image is regenerated.
6. Given a finished mosaic run with nothing changed, when the command is rerun, then no panel is reprocessed.
7. Given a panel that cannot be plate solved and has no coordinates in its headers, when the run executes with the skip policy, then a warning names the panel and the mosaic is produced without it.
8. Given the same panel with the abort policy, when the run executes, then it stops with an error naming the panel and produces no stitched image.
9. Given a panel that cannot be plate solved but whose headers contain sky coordinates, when the run executes, then the panel is placed using those coordinates.
10. Given a mosaic with an output scale of 0.5, when stitched, then the stitched image has half the width and height of the full-size canvas and annotation still lines up with stars.
11. Given a 40 panel mosaic of 3008 x 3008 pixel frames, when stitched with a reduced output scale on a machine with limited memory, then the run completes without an out-of-memory failure.
12. Given annotation enabled, when the stitched image is annotated, then labels of known deep-sky objects fall on the correct positions.
13. Given a project without mosaic mode, when processed with the new version, then the output is identical to the previous version.
14. Given the mosaic is configured, when the user reads the documentation, then every new setting is described with its default and an example.
15. Given a panel with only 3 frames, when stacked, then a valid stack is produced without error.

## Definition of Done

- All user acceptance tests pass.
- The synthetic ground-truth stitching test passes within the agreed tolerance and seam threshold.
- A mosaic reference-image test exists and its picture has been visually checked.
- The 40 panel M8 dataset has been stitched manually, with outputs on drive E:, and visually compared with the reference result.
- Projects without mosaic mode produce unchanged output; all existing tests pass.
- The README documents all new settings and the mosaic workflow.
- A new minor version entry is added to the version history and the configuration schema reference is regenerated and committed.
- The improvement and to-do documents no longer list mosaic building as an unrealized low priority item.

## Out of Scope

- Several nights per panel (panels containing sessions); the design must not block it.
- Registration of panels by star patterns without plate solving or header coordinates.
- Manual panel placement by user-entered offsets.
- Multi-band (Laplacian pyramid) blending and seam-finding cuts.
- Mosaics of non-linear (already stretched) data.
- A graphical preview of the panel layout.
- Replacing the existing plate solving feature.

## Further Notes

Assumptions recorded where the planning input left points open:

- Config structure: a new top-level `mosaic` section with keys `enabled` (default false), `panels` (optional explicit list of name and directory, same shape as a session), `onUnsolvedPanel` (`skip` default or `abort`), `normalizeScale` (default true), `matchBackground` (`none`, `offset`, `plane`; default `plane`), `outputScale` (default 1.0, range above 0 up to 1), and `resampling` (default Lanczos). Polynomial background matching of higher degree is a possible later extension.
- Panel discovery: automatic, each subdirectory of the lights directory is a panel; an explicit `panels` list overrides it. Internally each panel is a session, so the existing frame discovery, calibration and caching are reused.
- Failed plate solving: default is skip with a warning. Placement sources in order: plate solver with header RA/DEC hint, then WCS already present in the headers. Header-only placement is flagged in the report as lower confidence.
- Blending: weight is the distance to the nearest valid-pixel edge of the panel; pixels are the weighted mean over all panels; no-data pixels have weight zero. Canvas pixel scale is the median panel pixel scale (divided by `outputScale`); orientation is north up, so panels are rotated as needed.
- Background matching: a global least-squares fit of per-panel offset (and plane) over overlap pixels, sigma-clipped to ignore stars, with one anchor panel fixed (the one closest to the canvas centre).
- Phase 1 delivers placement, reprojection, feather blending and memory-safe output; Phase 2 adds normalization and background matching. Both belong to this specification.
- With 3 frames per panel, stacking rejection must cope with N=3; if the default performs poorly, the documented recommendation for mosaics is a median or non-rejecting stack. To be checked in manual validation.
- Assumed: per-panel stacks are written as FITS with WCS header keywords written by the stage (open for architect review).
- Version bump: minor (new optional key, mosaic off by default).

---

## Technical Annex
> Written against codebase as of: 2026-12-30 (commit 321b89b)

### Architectural Decisions

- New package `ch.obermuhlner.kimage.astro.mosaic`; new stage invoked from `AstroProcess.processAstro` between stack and enhance. `core.image.stack.Stack` is not changed.
- Config: add `MosaicConfig` data class in `AstroProcess.kt`, field `mosaic: MosaicConfig` in `ProcessConfig`; extend `defaultAstroProcessConfigText`; update README.md and `version-history.yaml` (minor bump); `ConfigSchemaTest` regenerates `src/test/resources/config-schema.txt`, which is committed.
- Panels reuse `SessionConfig` and `findInputFrames` (`InputFrames.kt`). With `mosaic.enabled`, sessions are not merged into one stack; calibrate, align and stack run once per panel, each in its own output directory (for example `astro-process/panels/<name>/{calibrated,aligned,stacked}`). Existing skip-if-output-exists and `dirty` propagation apply per panel; any regenerated panel marks the mosaic stage dirty.
- Placement: reuse the `platesolve.PlateSolver` interface (`solve(image, inputFile, searchRa, searchDec, searchRadius)`), wrapped by a `PanelWcsResolver` that tries (1) solver with RA/DEC header hint (`AstapPlateSolver` in production), (2) WCS from FITS header via `WCSParser`/`WcsTransform` (ASIAIR TAN-SIP). Tests inject a fake solver/resolver with known WCS.
- Canvas: pure function `computeCanvas(footprints, scale)` returning width, height, TAN reference point, pixel scale, orientation and per-panel offsets; panel footprints from projecting panel corners with `GnomonicProjection`.
- Reprojection: per canvas pixel, inverse TAN to sky, then through the panel WCS (including SIP) to panel pixel, resampled with the Lanczos `Resampling` used by `AlignStars.applyTransformationToImage`; produces panel data plus a valid mask.
- Blending: `FeatherWeights` (distance transform of the valid mask), weighted-mean accumulation of `sum(w*v)` and `sum(w)`; zero coverage left at 0 with a coverage mask.
- Matching: `PanelMatching` solves per-panel gain/offset (and plane) by least squares over sampled overlap pixels, sigma-clipped (`core.math`); may reuse `astro.background.PolynomialBackground`.
- Memory: process the canvas in row bands, loading only panels that intersect the band, one panel at a time; accumulation with banded `FloatMatrix` or `core.huge.HugeMultiDimensionalFloatArray`; `outputScale` applied by choosing the canvas pixel scale directly rather than resizing a full canvas; up-front canvas size check with a clear error.
- WCS output: write TAN WCS (CRVAL, CRPIX, CD) on the mosaic image; verify how `AstroProcess` and `StackedMetadata` propagate WCS to annotate and make them use the mosaic output.
- Report: a mosaic report (style of `AlignReport`) with panel, placement source, offset, scale and overlap residual.
- Failure policy enum `Skip` / `Abort`.
- Extensibility: internal `Panel(name, sessions: List<SessionConfig>)` with a single session in v1.
- Docs: update IMPROVEMENTS.md section 10.6 and TODO.md section 3.1.

### Automated Testing Decisions

- Good tests assert externally visible behaviour (stitched pixels, canvas size, WCS values, warnings), not internals; ASTAP is never run in tests.
- Unit tests: `computeCanvas`; reprojection (identity, integer and sub-pixel shift, rotation); `FeatherWeights`; `PanelMatching` (recovers known gain/offset/plane); placement fallback order and failure policy with a fake solver.
- Synthetic ground-truth test: a large synthetic image (stars plus gradient) cut into overlapping panels with known WCS and per-panel gradient/scale error; run the mosaic stage with injected WCS; assert reconstruction RMS error and a seam metric below thresholds; a companion test with matching off shows the matching is effective. Written first (TDD).
- Reference-image test via `AbstractImageProcessingTest.assertReferenceImage`; the PNG must be opened and visually verified.
- Integration test in the style of `AstroProcessIntegrationTest` with 2 to 3 synthetic panel directories and a fake solver, covering resumability (unchanged rerun does nothing, changed panel restitches) and output WCS; visual verification required.
- Run `ConfigSchemaTest` and commit the regenerated schema.
- Prior art: frame matching and multi-night session tests, `AlignStars` transformation tests, `AbstractImageProcessingTest` reference tests.
- Manual validation only: the M8 40 panel dataset, outputs on E:.
