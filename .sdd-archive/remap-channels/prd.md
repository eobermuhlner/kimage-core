# PRD: remapChannels Enhance Step

## Problem Statement

Astrophotographers shooting with One-Shot Color (OSC) cameras and dual-narrowband filters (e.g. Ha+Oiii) receive images where narrowband signals are recorded on unexpected channels — for example, Ha on Red and Oiii on both Green and Blue. The current pipeline has no step to reassign or mix channels with weighted coefficients, making it impossible to produce standard narrowband composites (such as mapping Oiii to both Green and Blue output channels) without external tools.

## Solution

Add a new `remapChannels` enhance step that applies a configurable 3×3 linear channel mix to an RGB image. Each output channel (Red, Green, Blue) is computed as a weighted sum of the three input channels. Results are clamped to [0, 1]. Default weights form the identity matrix (pass-through), so omitting an output channel's config leaves it unchanged.

Typical Ha+Oiii YAML config (Ha on Red, Oiii on Blue → remap Oiii to both Green and Blue):

```yaml
enhance:
  steps:
    - remapChannels:
        green:
          blue: 1.0
        blue:
          blue: 1.0
```

## User Stories

1. As an astrophotographer, I want to remap input channels to output channels using weighted coefficients, so that I can create narrowband composites from OSC dual-narrowband captures.
2. As an astrophotographer, I want to map the Blue input channel to both Green and Blue output channels, so that Oiii data appears in both channels of the final RGB image.
3. As an astrophotographer, I want the Red channel to pass through unchanged when I only configure Green and Blue remapping, so that I do not need to repeat the identity mapping explicitly.
4. As an astrophotographer, I want to blend multiple input channels into a single output channel using weights, so that I can create smooth transitions between narrowband signals.
5. As an astrophotographer, I want output pixel values to be automatically clamped to [0, 1], so that downstream enhance steps receive valid pixel data without needing an explicit clamp step.
6. As an astrophotographer, I want the `remapChannels` step to be placeable anywhere in the enhance step list, so that I can apply it before or after stretching or other corrections.
7. As an astrophotographer, I want the default behaviour of `remapChannels` (with no overrides) to produce an identical image, so that adding the step without configuration is safe and non-destructive.
8. As an astrophotographer, I want the README to document the `remapChannels` step with a Ha+Oiii example config, so that I can discover and apply it without reading source code.
9. As a pipeline developer, I want the channel mix logic isolated in a testable core module, so that I can verify the math independently from the full astro pipeline.

## Implementation Decisions

### Module 1 — `core.image.remap` (new)

A new file `ChannelRemap.kt` in `core.image.remap` exposes an extension function on `Image` that applies the 3×3 linear mix and clamps output to [0, 1]. It returns a new `MatrixImage` and does not mutate the receiver. This follows the same structural pattern as `core.image.whitebalance.Whitebalance.kt`.

The function signature encodes the 3×3 matrix as nine explicit `Double` parameters (three per output channel: `redFromRed`, `redFromGreen`, `redFromBlue`, etc.) to keep the core function free of pipeline config types.

### Module 2 — `astro.process` wiring

Two new config data classes (from the prototype agreed in the design session):

```
RemapChannelWeightsConfig(red: Double = 0.0, green: Double = 0.0, blue: Double = 0.0)

RemapChannelsConfig(
  red:   RemapChannelWeightsConfig = RemapChannelWeightsConfig(red = 1.0),
  green: RemapChannelWeightsConfig = RemapChannelWeightsConfig(green = 1.0),
  blue:  RemapChannelWeightsConfig = RemapChannelWeightsConfig(blue = 1.0),
)
```

Wiring additions (all in `AstroProcess.kt`):
- `RemapChannels` value added to `EnhanceStepType`
- `remapChannels: RemapChannelsConfig?` nullable field added to `EnhanceStepConfig`
- `remapChannels != null -> EnhanceStepType.RemapChannels` branch added to the `type` computed getter
- Execution branch in the enhance `when` dispatch that reads `remapChannels!!` config and delegates to the `core.image.remap` extension function

### Execution semantics

```
new_R = clamp(old_R * red.red   + old_G * red.green   + old_B * red.blue)
new_G = clamp(old_R * green.red + old_G * green.green + old_B * green.blue)
new_B = clamp(old_R * blue.red  + old_G * blue.green  + old_B * blue.blue)
```

Clamping is per-pixel, per-channel, to [0.0, 1.0].

### README update

A new `remapChannels` section is added to the enhance steps reference in `README.md`, documenting all six weight parameters and including the Ha+Oiii worked example.

## Testing Decisions

Good tests verify observable output behaviour, not internal wiring. Tests should not assert on intermediate values or internal config fields — they should assert on the resulting pixel data.

### Module 1 — core unit test (`ImageChannelRemapTest`)

Extends `AbstractImageProcessingTest` and uses `assertReferenceImage`. Test cases:

- Identity mapping (all defaults) produces pixel-identical output to the input.
- Swapping Red and Green channels produces the expected image (assertReferenceImage comparison).
- Mapping Blue to both Green and Blue (Ha+Oiii case) produces the expected image.
- Weights that would produce out-of-range values are clamped (e.g., weight of 2.0 on a bright channel does not exceed 1.0 in the output).

Prior art: `ImageChannelTest` in the same test tree uses the same `assertReferenceImage` harness for channel-level verification.

### Module 2 — config unit test (`AstroProcessConfigTest`)

Adds assertions to the existing `EnhanceStepConfig mapping to EnhanceStepType` test:

- `EnhanceStepConfig(remapChannels = RemapChannelsConfig()).type == EnhanceStepType.RemapChannels`

Also adds a test for `RemapChannelsConfig` defaults:

- Default `RemapChannelsConfig` produces identity weights (red.red == 1.0, green.green == 1.0, blue.blue == 1.0, all cross-weights == 0.0).

### Module 2 — integration test (`AstroProcessIntegrationTest`)

Adds one test following the existing single-step pattern:

- `processAstro runs with enhance using remapChannels` — configures the Ha+Oiii mapping and calls `assertAstroProcess`. After the first run, the reference PNG must be opened and visually verified before committing.

Prior art: all single-step tests in `AstroProcessIntegrationTest` (e.g., sigmoid, deconvolution, GHS tests).

## Out of Scope

- Non-RGB images (grayscale, FITS with non-standard channels) — the step operates on Red, Green, Blue channels only.
- Named presets (e.g., `preset: HaOiii`) — users specify weights explicitly; the README example covers discovery.
- Normalization mode — only clamping is supported; global normalization can be achieved with an existing downstream step.
- Alpha channel remapping.
- More than three output channels.

## Further Notes

- The step is most useful before stretching, immediately after stacking, when channel data is still linear.
- Weights do not need to sum to 1.0; the only constraint is that out-of-range results are clamped.
- The `CompositeChannels` step (which composites from separate registered sources) is a different operation and is not replaced or modified by this feature.
