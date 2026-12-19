## Problem Statement

The astro enhancement pipeline has `crop` and `rotate` geometric steps but no way to resize an image. Users who want to upscale a stacked result (e.g. for printing or to complement a drizzle workflow) or downscale for sharing must rely on external tools after the pipeline completes.

## Solution

Add a `scale` enhance step that resizes the image by a uniform factor using a configurable interpolation algorithm. The step integrates into the existing enhancement pipeline like `crop` or `rotate`, and is declared in YAML with a `factor` and an optional `scaling` algorithm.

## User Stories

1. As a pipeline user, I want a `scale` enhance step in YAML, so that I can resize my stacked image without leaving the pipeline.
2. As a pipeline user, I want to specify a single `factor` (e.g. `2.0` for 2×), so that width and height are scaled uniformly without needing to specify separate X/Y values.
3. As a pipeline user, I want the default scaling algorithm to be `Bicubic`, so that I get smooth results without having to configure anything extra.
4. As a pipeline user, I want to choose between `Nearest`, `Bilinear`, and `Bicubic` interpolation, so that I can trade quality for speed when needed (e.g. quick previews).
5. As a pipeline user, I want to use `scale` in a nested branch, so that I can produce both a full-resolution and a half-resolution output in one pipeline run.
6. As a pipeline user, I want the scaled output image dimensions to be exactly `floor(width * factor)` × `floor(height * factor)`, so that the result is predictable.
7. As a pipeline user, I want `scale` to appear in the README step reference, so that I can discover and understand it without reading source code.
8. As a pipeline user, I want YAML configuration errors on unknown `scaling` values to surface clearly, so that I am not silently given the wrong algorithm.

## Implementation Decisions

- **New config class** `ScaleConfig` with two fields:
  - `factor: Double = 1.0` — uniform scale applied to both width and height
  - `scaling: Scaling = Scaling.Bicubic` — interpolation algorithm (`Nearest`, `Bilinear`, `Bicubic`)

- **Wire-up follows the existing pattern** for simple geometric steps (`Crop`, `Rotate`):
  - Add a nullable `var scale: ScaleConfig? = null` field to `EnhanceStepConfig`
  - Add `Scale` to `EnhanceStepType`
  - Add `scale != null -> EnhanceStepType.Scale` to the `type` getter
  - Add an `EnhanceStepType.Scale` execution branch that calls `image.scaleBy(factor, factor, scaling = scaling)`

- **Core infrastructure already exists** — `Image.scaleBy(scaleX, scaleY, scaling)` in `core.image.scaling` delegates to per-channel `Matrix.scaleBy`, which supports all three `Scaling` algorithms. No changes needed in `core/`.

- **`Scaling` enum** lives in `core.matrix.scaling`. It must be imported in `AstroProcess.kt` for use in `ScaleConfig`.

- **README** must be updated: add `scale` to the enhance step reference list, following `crop` and `rotate`, with parameter documentation and a YAML example.

## Testing Decisions

A good test for this step verifies the output image dimensions and pixel content against a reference image — it does not test internal interpolation math (that is already covered by core matrix tests).

- **Integration test in `AstroProcessIntegrationTest`** using `assertAstroProcess`, following the exact same pattern as all other step tests in that file. One test per meaningful configuration:
  - `scale` with `factor: 2.0` and default `Bicubic` algorithm
  - `scale` with `factor: 0.5` (downscale) and `Nearest` algorithm
- The reference images are generated on first run and committed to `test-results/`. The output must be **visually inspected** before committing — per CLAUDE.md, the reference does not self-certify visual correctness.
- No unit test for `ScaleConfig` deserialization is needed; YAML round-trip behavior is covered by the integration tests.

## Out of Scope

- Separate `scaleX` / `scaleY` parameters (anisotropic scaling) — decided against; single `factor` is sufficient.
- `scaleTo(width, height)` fixed-pixel-dimension variant — not requested.
- `scaleToKeepRatio` fit-within-bounding-box variant — not requested.
- Drizzle-style sub-pixel offset parameters — not requested.

## Further Notes

- `Scaling.Bicubic` is the correct default: it is already the default in `Image.scaleBy` and `Matrix.scaleBy` and produces the best results for astrophotography upscaling.
- The `factor` default of `1.0` is a no-op; users must specify a meaningful value.
- `ScaleConfig` should be placed near `RotateConfig` and `RectangleConfig` in `AstroProcess.kt` for discoverability.
