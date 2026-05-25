# PRD: Named Signal Extraction for `remapChannels`

## Problem Statement

The `remapChannels` enhance step allows OSC astrophotographers to mix input channels into output channels using a fixed 3×3 weight matrix. However, when processing dual-narrowband or tri-narrowband captures, users often need to:

1. Blend multiple input channels into a named signal (e.g. combine 70% Green and 30% Blue into an "OIII" signal)
2. Apply a non-linear transform to that signal (e.g. gamma correction) to compensate for different sensitivities between emission bands
3. Route the transformed signal into one or more output channels

The current step forces users to flatten this two-stage operation into a single weight matrix, which makes the intent opaque and makes it impossible to apply per-signal transforms.

## Solution

Extend the `remapChannels` enhance step with an optional `signals` block. A signal is a named intermediate value computed from a weighted mix of raw input channels (Red, Green, Blue), optionally transformed, and clamped to [0, 1]. Signals can then be used as sources alongside raw channel names in the output channel weight maps.

Existing YAML configurations continue to work unchanged — the `signals` block is purely additive.

## User Stories

1. As an astrophotographer, I want to define a named "OIII" signal from a weighted mix of the Green and Blue channels, so that I can reuse the same blend in multiple output channels without repeating the weights.
2. As an astrophotographer, I want to apply a power-law gamma transform to an extracted signal, so that I can correct for non-linear sensitivity differences between emission bands before routing to output channels.
3. As an astrophotographer, I want to apply a linear scale-and-offset transform to an extracted signal, so that I can rescale dim narrowband signals to a usable brightness range before mixing.
4. As an astrophotographer, I want to route a named signal into the Green output channel with weight 1.0, so that I can implement a HOO palette where OIII drives both Green and Blue without duplicating the blend definition.
5. As an astrophotographer, I want to mix a named signal and a raw channel in the same output channel weight map, so that I can blend, for example, 30% Ha (from Red) and 70% OIII into a single output channel.
6. As an astrophotographer, I want the `signals` block to be optional, so that all my existing `remapChannels` configurations continue to work without modification.
7. As an astrophotographer, I want invalid signal or channel names in the weight maps to produce a clear error message at pipeline start, so that typos in YAML do not silently produce black output channels.
8. As an astrophotographer, I want signal extraction to happen before any output channel mixing, so that signal transforms are applied consistently regardless of which output channels reference them.
9. As an astrophotographer, I want the output pixel values to still be clamped to [0, 1] after mixing, so that the downstream stretch steps receive valid linear data.
10. As an astrophotographer, I want to omit the `transform` block from a signal definition, so that I can use a signal purely as a named alias for a channel blend without any transform.
11. As an astrophotographer, I want the `remapChannels` step description in README to document the `signals` syntax with a concrete narrowband example, so that I can understand the feature without reading source code.
12. As a pipeline developer, I want the signal extraction logic encapsulated in the core `ChannelRemap` module with a clean interface, so that it can be tested in isolation from the config and pipeline wiring.

## Implementation Decisions

### Module: Core signal-aware remap function (`ChannelRemap`)

A new function replaces the existing parameter-heavy overload as the canonical implementation. It accepts:
- A map from signal name to signal spec (mix weights from raw channels + optional transform)
- A map from output channel to a weight map whose keys are the union of raw channel names and signal names

The existing named-parameter overload (`remapChannels(redFromRed, ...)`) is kept for backward compatibility but can delegate to the new function internally.

Evaluation order per pixel:
1. Compute each signal: weighted sum of raw channel values → apply optional transform → clamp to [0, 1]
2. Compute each output channel: weighted sum over the combined namespace (raw channels ∪ signals)
3. Clamp output channel value to [0, 1]

Signals are evaluated once per pixel; the results are reused across all output channels that reference them.

### Module: Config classes (`AstroProcess`)

New config types:

- `SignalTransformConfig` — flat data class with a `type: String` discriminator (`"power"` or `"linear"`), plus `gamma: Double` (default `1.0`), `scale: Double` (default `1.0`), and `offset: Double` (default `0.0`). Fields not relevant to the selected type are ignored. This is consistent with the project's SnakeYAML-compatible config pattern.

- `SignalConfig` — data class with `from: Map<String, Double>` (source raw channel name → weight) and `transform: SignalTransformConfig?` (default `null`).

- `RemapChannelsConfig` — add `signals: Map<String, SignalConfig> = emptyMap()`. Replace the three `RemapChannelWeightsConfig` fields (`red`, `green`, `blue`) with `Map<String, Double>`, defaulting to identity (`mapOf("red" to 1.0)` etc.). `RemapChannelWeightsConfig` is removed.

The `from` map in `SignalConfig` accepts only raw channel names (`red`, `green`, `blue`). Signal names are not valid keys in `from` (no chaining).

### Validation (wiring in `AstroProcess`)

Eager validation at the start of the `RemapChannels` enhance step, before any pixel work:
- Each key in every `SignalConfig.from` map must be a raw channel name. Unknown key → `IllegalArgumentException`.
- Each key in every output channel weight map must be either a raw channel name or a declared signal name. Unknown key → `IllegalArgumentException`.

### YAML shape

```yaml
remapChannels:
  signals:
    oiii:
      from:
        green: 0.7
        blue: 0.3
      transform:
        type: power
        gamma: 1.2
    ha:
      from:
        red: 1.0
  red:
    ha: 1.0
  green:
    oiii: 0.8
    ha: 0.2
  blue:
    oiii: 1.0
```

(Prototype-derived; encodes the agreed YAML contract more precisely than prose.)

### README update

The `remapChannels` entry in the step reference and the OSC dual-narrowband worked example are updated to document the `signals` block, including at minimum one concrete narrowband example using `power` transform.

## Testing Decisions

**What makes a good test here:** test the externally observable pixel values produced by the function, not the internal signal computation steps. Do not mock the matrix internals. Tests should use small synthetic images (1×1 or 3×3) so expected values can be calculated by hand, plus reference-image tests for visual scenarios.

### `ImageChannelRemapTest` (unit, prior art: existing tests in this file)

Tests target the new core function in `ChannelRemap` directly, bypassing config and pipeline:

- Signal extraction produces the correct weighted mix of raw channels
- `power` transform is applied correctly (`value ^ gamma`) before clamping
- `linear` transform is applied correctly (`scale * value + offset`) before clamping
- Signal values are clamped to [0, 1] after transform (over-range mix + boost cannot exceed 1.0)
- Output channel values are clamped to [0, 1] after mixing
- A signal can be referenced by multiple output channels and produces identical values in each
- Unknown signal name in output weight map throws `IllegalArgumentException`
- Unknown channel name in signal `from` map throws `IllegalArgumentException`
- Empty `signals` map produces the same result as the existing identity mapping

Use `assertReferenceImage` for the HOO-palette scenario (visual correctness). Use `assertEquals` with a tolerance for the arithmetic unit tests.

### `AstroProcessIntegrationTest` (integration, prior art: `processAstro runs with enhance using remapChannels`)

One test: `processAstro runs with enhance using remapChannels with named signals`. Configures a `RemapChannelsConfig` with at least one signal using a `power` transform and routes it into two output channels. Uses `assertAstroProcess` (reference-image harness). After first run, the reference PNG in `test-results/` must be opened and visually verified before committing.

## Out of Scope

- Signal chaining (signals referencing other signals in their `from` map)
- Transform types beyond `power` and `linear`
- Signals referencing channels other than Red, Green, Blue (e.g. Gray, Luminance)
- Negative weights in `from` or output maps (not validated; behaviour is whatever the clamp produces)
- Per-signal normalization (normalizing weights so they sum to 1.0)
- UI or config-wizard support for constructing signal definitions

## Further Notes

- The `remapChannels` step is most effective before stretching while channel data is still linear. This applies equally to signal extraction — transforms like `power` have different effects on linear vs. stretched data.
- The `linear` transform (`scale * value + offset`) can produce values outside [0, 1] for arbitrary parameters; the post-transform clamp handles this. Users should be aware that negative offsets will clip shadow detail.
- `SignalTransformConfig` uses a flat struct with ignored fields (rather than a sealed class) because SnakeYAML does not support Kotlin sealed class deserialization without custom type resolvers. This is consistent with how `EnhanceStepConfig` and other discriminated configs are handled in the project.
