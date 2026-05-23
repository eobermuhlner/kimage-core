# PRD: RCD Debayer Algorithm

## Problem Statement

Astrophotographers shooting dual-narrowband targets (e.g. Hα in Red cells, OIII in Blue cells) suffer from visible interpolation artifacts when debayering with existing algorithms. Standard algorithms — including AMaZE, VNG, and PPG — compute color differences or gradients and assume that all three color channels carry meaningful signal. When Green Bayer cells contain near-zero signal, as is typical in narrowband setups, difference-based interpolation becomes unstable and produces zipper artifacts, color fringing, and noise amplification in the output image. Even broadband RGB images can exhibit similar artifacts in high-contrast edges. The pipeline currently offers no algorithm specifically designed to handle these signal-imbalance conditions.

## Solution

Add the RCD (Ratio Corrected Demosaicing) algorithm as a new entry in the `DebayerInterpolation` enum. RCD interpolates color *ratios* (R/G and B/G) rather than absolute color differences, which keeps the interpolation numerically stable even when one channel has near-zero values across large image regions. RCD is the standard published algorithm by Jacek Gozdz and is the demosaicing algorithm of choice in dedicated astrophotography tools (ASTAP, LibRaw). It also produces high-quality results on broadband RGB frames, making it a sound general-purpose default. The default interpolation in `DebayerConfig` will be changed from AMaZE to RCD.

## User Stories

1. As an astrophotographer shooting dual-narrowband, I want to debayer my frames with RCD, so that I get fewer zipper and fringing artifacts in the channel with near-zero signal.
2. As an astrophotographer, I want RCD to be the default debayer algorithm, so that I get good results out of the box without manually configuring interpolation.
3. As a broadband RGB astrophotographer, I want RCD to produce quality results comparable to AMaZE, so that switching to the new default does not degrade my workflow.
4. As a pipeline user, I want to select RCD via `interpolation: "RCD"` in `kimage-astro-process.yaml`, so that I can opt in explicitly when needed.
5. As a pipeline user, I want to specify RCD in the format stage, calibration stage, or as an enhance step, so that I have the same flexibility I have with all other debayer algorithms.
6. As a pipeline user, I want the channel gain parameters (`red`, `green`, `blue`) to work with RCD the same way they do with all other algorithms, so that white balance correction is not affected by algorithm choice.
7. As a pipeline user, I want bad-pixel cleanup to work with RCD the same way it works with other algorithms, so that hot/stuck pixels are handled before RCD interpolation runs.
8. As a developer, I want RCD included in the automated reference image test suite for all four Bayer patterns, so that regressions are caught by CI.
9. As a developer, I want a dedicated narrowband test that exercises near-zero-signal conditions, so that the core stability property of RCD is verified and protected against regressions.
10. As a pipeline user, I want the README to document RCD alongside the other algorithms, so that I can understand when to use it and what to expect.

## Implementation Decisions

### Module: `DebayerInterpolation` enum
- Add `RCD` as a new enum entry in the existing `DebayerInterpolation` enum.
- No new parameters or configuration fields are needed; RCD carries the same zero-configuration contract as all other algorithms.

### Module: RCD interpolation implementation
- Implement the RCD algorithm as a new branch in the existing `when (interpolation)` dispatch in the debayer function.
- The algorithm operates at full resolution (same as Bilinear, AHD, AMaZE, VNG, PPG).
- The algorithm interpolates color ratios R/G and B/G using horizontal and vertical gradient estimates from the mosaic.
- A fixed internal epsilon (e.g. `1e-5`) is used to avoid division-by-zero when the Green channel is near zero. This value is not user-configurable.
- The algorithm is based on the standard published RCD specification (Jacek Gozdz), cross-referenced with the LibRaw/RawTherapee reference implementations.
- Output is a full-resolution 3-channel RGB `MatrixImage` — identical contract to all other full-resolution algorithms.

### Module: `DebayerConfig` default
- Change the default value of `interpolation` in `DebayerConfig` from `AMaZE` to `RCD`.
- Existing YAML configs that explicitly set `interpolation: "AMaZE"` are unaffected.

### Module: `README.md` documentation
- Add `RCD` to the list of debayer algorithm options in all three places where the algorithm list appears (format stage, calibration stage, enhance step).
- Add a description of RCD in the algorithm reference section alongside the existing descriptions for AHD, GLI, VNG, PPG, and AMaZE.
- Update any prose that references AMaZE as the highest-quality or recommended algorithm.

## Testing Decisions

### What makes a good test
- Tests assert on observable output (pixel values, reference images, statistical properties) — not on internal implementation steps like which intermediate matrices were computed.
- Reference image tests capture the full pixel-level output and protect against unintended regressions. A new reference image is generated on first run and committed to the repository.
- Property tests assert on structural invariants (non-trivial output, stability bounds) rather than exact values, making them robust to minor algorithm tweaks.

### Tests to add

**`ImageDebayerTest` — reference image coverage (prior art: existing all-patterns × all-algorithms loop)**
- The existing test iterates `BayerPattern.entries × DebayerInterpolation.entries` and calls `assertReferenceImage`. Adding `RCD` to the enum automatically includes it in this loop, generating four new reference images (one per Bayer pattern) on first run.
- No new test method is needed; the coverage is inherited automatically.

**Narrowband stability test — new dedicated test (prior art: `should VNG debayer produce non-trivial output` and `should GLI debayer edge pixels without artifacts`)**
- Construct a synthetic Bayer mosaic image where Green cells have near-zero values (e.g. `0.0`) and Red/Blue cells carry non-trivial signal.
- Debayer with `DebayerInterpolation.RCD`.
- Assert that all output pixel values are within a stable bounded range (e.g. no NaN, no Infinity, no values outside `[0.0, 1.0]` after clamping) across all three output channels.
- Assert that the Red and Blue output channels are non-trivially populated (have values above a small epsilon), demonstrating that the ratio-based interpolation propagated signal correctly.
- Use `assertReferenceImage` to lock the output for regression detection.
- Location: `ImageDebayerTest` (same class as the edge-artifact and non-trivial-output tests above) or a dedicated `ImageRcdDebayerTest` if the test grows beyond a few assertions.

## Out of Scope

- Half-resolution RCD variant (analogous to `SuperPixelHalf`) — not requested; the full-resolution implementation covers the stated use cases.
- Per-algorithm parameters or user-configurable epsilon — RCD uses a fixed internal constant like all other algorithms in this codebase.
- Automatic algorithm selection based on FITS header content (e.g. auto-choosing RCD when narrowband filter metadata is present) — this would require significant pipeline logic and is not requested.
- Changes to bad-pixel detection or cleanup logic — `findBayerBadPixels` and `cleanupBayerBadPixels` are algorithm-agnostic and require no changes.
- Integration test additions in `AstroProcessIntegrationTest` for RCD — the unit-level reference image tests provide sufficient coverage; a full pipeline integration test is not required for this change.

## Further Notes

- The reference implementation to cross-check against is the RCD demosaicing code in LibRaw (`src/demosaic/rcd.cpp`) and/or RawTherapee. The algorithm is also described in the original paper: Gozdz, J. (2014). *RCD: Ratio Corrected Demosaicing*. The core idea is that the ratio `R(x,y) / G(x,y)` varies slowly across a scene, so interpolating the ratio and multiplying by the interpolated Green value is more stable than interpolating Red directly.
- Dual-narrowband users will typically follow debayering with a `remapChannels` enhance step to construct an SHO or HOO palette — RCD's improvement is upstream of that step and is transparent to it.
- The README currently lists the interpolation algorithms in priority/quality order with a short description for each. The RCD entry should be positioned as the recommended general-purpose algorithm, noting its particular advantage for narrowband frames.
