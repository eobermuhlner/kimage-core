# PRD: Narrowband Alignment Pre-Stretch

## Problem Statement

When processing narrowband astrophotography light frames (e.g. H-alpha, OIII), the star-based alignment step silently fails. Narrowband images suppress most of the visible spectrum and transmit only a narrow emission band, resulting in very faint stars — typically 1–5% of the sensor's full-scale range. The alignment algorithm finds stars by looking for local brightness maxima above an absolute threshold of 0.2 (20% of full scale). Because narrowband stars fall well below this threshold, zero stars are detected, no alignment transform can be computed, and the pipeline logs "Failed to align" for every frame. The user ends up with either no stacked output or a misaligned stack with severe smearing.

The same failure occurs in the `stars` diagnostic command and in the `removeStars` enhance step, both of which also call the star-detection algorithm on images that have not yet been brightness-stretched.

## Solution

Before calling the star-detection function, automatically apply an astronomical auto-stretch (STF — Screen Transfer Function) to a temporary copy of the image. The stretch maps the image's background to a target brightness and expands its dynamic range so that faint stars are clearly above the detection threshold. The original (un-stretched) image is still used for the actual alignment transform computation — the stretch is only a pre-processing step for star detection. This fix is transparent: no configuration change is required from the user, and it is equally correct for bright broadband images (the brightest pixels remain the brightest after stretching).

## User Stories

1. As an astrophotographer processing narrowband (H-alpha, OIII, SII) light frames, I want alignment to succeed without adjusting any configuration, so that I can process narrowband data as easily as broadband data.
2. As an astrophotographer using a dual-narrowband filter (e.g. Optolong L-eNhance), I want the alignment step to find stars reliably even though most of the sensor signal is suppressed, so that my stacked frames are sharp and well-registered.
3. As an astrophotographer running the `stars` diagnostic command on a narrowband image set, I want star count and FWHM values to be reported accurately, so that I can assess image quality before committing to a long calibration/alignment/stack run.
4. As an astrophotographer using the `removeStars` enhance step on a narrowband stacked image, I want star detection to succeed so that stars are correctly separated from the nebula background.
5. As an astrophotographer with a working broadband pipeline, I want the narrowband fix to not affect my existing results, so that I do not need to re-validate my broadband processing runs.
6. As an astrophotographer running alignment on a mixed set (some exposures brighter than others), I want star detection to be robust to frame-to-frame brightness variation, so that no frames are silently dropped due to one dark outlier.
7. As a developer maintaining the pipeline, I want the pre-stretch logic to live in one place, so that future changes to the star-detection pre-processing only need to be made once.
8. As a developer writing tests, I want a clear unit test that documents the dark-image failure mode and its fix, so that a regression is immediately visible if the pre-stretch is accidentally removed.

## Implementation Decisions

### 1. Pre-stretch is always applied before star detection — no configuration flag

The STF pre-stretch is unconditionally applied at every star-detection call site. A user-facing toggle was considered and rejected: the stretch is idempotent in effect (stars remain the brightest features after stretching) so there is no scenario where applying it produces worse alignment than not applying it. Eliminating the flag reduces the configuration surface and removes a source of confusion for users.

### 2. All four star-detection call sites receive the pre-stretch

The pre-stretch is applied at every location in the pipeline where star detection is invoked:
- The alignment stage when finding stars in the reference light frame
- The alignment stage when finding stars in each subsequent light frame
- The `imageAnalysis` function backing the `stars` CLI command
- The `loadOrFindStars` function used by the `removeStars` enhance step

Applying the fix uniformly ensures that the same class of failure cannot recur silently in any part of the pipeline.

### 3. The pre-stretch logic lives in a private helper function in the pipeline orchestrator

A single private function — conceptually `prepareImageForStarFinding(image)` — wraps the call to the STF stretch and is invoked at all four call sites. This keeps `findStars` as a pure, side-effect-free function with no dependency on the stretch module. The helper is intentionally thin: it only calls the existing `stretchAutoSTF` with its default parameters and returns the stretched image.

### 4. `findStars` is not modified

The star-detection function (`findStars`) remains unchanged. It is a pure function that operates on whatever image it is given. Baking the pre-stretch into `findStars` itself would (a) couple the alignment package to the colour/stretch package, (b) silently break existing unit tests that use synthetic images with non-astronomical brightness distributions, and (c) make it harder to test `findStars` in isolation.

### 5. STF stretch parameters use published defaults

The STF stretch uses `shadowClipping = 2.8` and `targetBackground = 0.1`, which are the standard PixInsight-derived defaults already established in the codebase for the `autoStretch` enhance step. `perChannel = false` is used so that luminance is estimated from the combined image rather than independently per channel, which is appropriate for grayscale star-position detection. No new parameters are exposed.

### 6. README documents automatic narrowband support in the `align` section

Because no YAML knob is added, the documentation change is a single explanatory sentence in the existing `align` configuration reference. Its purpose is to prevent users from searching for a `starThreshold` workaround that is no longer needed.

## Testing Decisions

**What makes a good test here:** Tests should verify observable behaviour — given an image with a specific brightness profile, `findStars` returns (or does not return) a set of stars with predictable positions and count. Tests must not assert on internal implementation details such as which intermediate function was called or how many BFS iterations occurred.

**Module under test:** The composition of `stretchAutoSTF` (from the stretch module) and `findStars` (from the align module). The helper function itself is private and not tested directly; what is tested is the externally visible result of the whole pre-detection pipeline.

**The key test — dark image regression:**
- Construct a synthetic grayscale image with a near-zero background and a single star-like peak at a brightness well below the default detection threshold (e.g. 0.05).
- Assert that `findStars` called directly on this image returns zero stars. This is the failing case that motivated the fix.
- Assert that `findStars` called on the auto-stretched version of the same image returns exactly one star at the correct position. This is the passing case.

**Prior art:** `FindStarsTest` already contains three tests that follow this exact pattern — construct a `MatrixImage` from a `DoubleMatrix`, place synthetic peaks at known coordinates, call `findStars`, and assert on the count and brightness of the returned `Star` list. The new test follows the same structure with the addition of a `stretchAutoSTF()` call between image construction and star detection.

**Modules with test coverage:**
- `FindStarsTest` — extended with the dark-image regression test described above
- No new test class is required

**Modules not tested directly:**
- The private `prepareImageForStarFinding` helper — tested indirectly through the integration between `stretchAutoSTF` and `findStars` in `FindStarsTest`
- The four updated call sites in the pipeline orchestrator — covered by the existing `AstroProcessIntegrationTest` suite

## Out of Scope

- Making `starThreshold` adaptive or statistics-based (e.g. median + k·sigma). The pre-stretch approach makes the existing absolute threshold work correctly; changing how the threshold is interpreted is a separate and independent improvement.
- Configuring STF stretch parameters (shadow clipping, target background) per alignment run. The defaults work correctly for all tested image types; per-run configuration can be added later if a concrete need arises.
- Changing the default value of `starThreshold`. It remains 0.2, which is correct for use on auto-stretched images.
- Fixing alignment robustness issues beyond star detection (e.g. quad-feature matching with too few stars, transformation matrix conditioning). Those are separate problems.
- Applying pre-stretch to the `normalizeBackground` stage or calibration stage.

## Further Notes

The `stretchAutoSTF` function used for the pre-stretch is the same function that the `autoStretch` enhance step applies to the final stacked image before display. Using it for star detection is consistent with its design intent: it is specifically calibrated for astrophotography dynamic ranges where background noise is near zero and signal peaks are faint.

The fix has no impact on pipeline output files. The stretched image is a transient in-memory value used only to compute star coordinates; it is never written to disk and does not affect the calibrated/aligned/stacked output in any way.
