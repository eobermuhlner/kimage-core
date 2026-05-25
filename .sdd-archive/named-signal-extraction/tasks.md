# Tasks: Named Signal Extraction for `remapChannels`

## Task 01-basic-signal-extraction

Deliver named signal extraction end-to-end for the pure weighted-mix case (no transforms). Covers all system layers: the core `remapChannels` function gains a new overload that accepts a named-signal map and a per-output-channel weight map; `RemapChannelsConfig` is refactored to use `Map<String, Double>` per output channel and gains a `signals` field; the `EnhanceStepType.RemapChannels` pipeline dispatch is updated to call the new core function with eager validation. Existing YAML configs (using `red`/`green`/`blue` keys under each output channel) continue to deserialize and route correctly.

### Implementation steps

- [x] Write unit tests in `ImageChannelRemapTest` for the new core function: signal weighted mix produces expected value, signal referenced in multiple output channels produces identical values in each, unknown signal name in output weight map throws `IllegalArgumentException`, unknown raw channel name in signal `from` map throws `IllegalArgumentException`, empty signals map with identity output weights produces pixel-identical output
- [x] Write a new integration test `processAstro runs with enhance using remapChannels with named signals` in `AstroProcessIntegrationTest`: configure a `RemapChannelsConfig` with one signal (no transform) routed into two output channels; use `assertAstroProcess`
- [x] Run new tests — confirm they all fail (target types and functions do not yet exist)
- [x] Define `SignalSpec(from: Map<String, Double>)` as a core-layer type in `ChannelRemap.kt`
- [x] Implement `Image.remapChannels(signals: Map<String, SignalSpec>, outputWeights: Map<Channel, Map<String, Double>>)` with two-phase evaluation per pixel: signals first (weighted sum of raw channels → clamp to [0, 1]), then output channels (weighted sum over raw channel names ∪ signal names → clamp to [0, 1])
- [x] Add `SignalConfig(from: Map<String, Double>)` data class to `AstroProcess.kt`
- [x] Replace the three `RemapChannelWeightsConfig`-typed fields in `RemapChannelsConfig` with `red/green/blue: Map<String, Double>` (identity defaults) and add `signals: Map<String, SignalConfig> = emptyMap()`; delete `RemapChannelWeightsConfig`
- [x] Update `AstroProcessConfigTest` to replace assertions that used `RemapChannelWeightsConfig` field access with assertions on the new map shape
- [x] Update the existing integration test `processAstro runs with enhance using remapChannels` to use the new `Map<String, Double>` API (e.g. `green = mapOf("blue" to 1.0)`)
- [x] Update the `EnhanceStepType.RemapChannels` dispatch in `AstroProcess.kt` to call the new core function; add eager validation before calling it (validate all signal `from` keys are raw channel names, all output weight map keys are raw channel names or declared signal names)
- [x] Run all tests — confirm they pass

### Acceptance criteria

- [x] A signal `{green: 0.7, blue: 0.3}` on pixel (green=0.5, blue=1.0) produces signal value 0.65 (± 1e-6)
- [x] A signal referenced in both green and blue output channels produces identical pixel values in both channels
- [x] Unknown signal name in an output channel weight map throws `IllegalArgumentException`
- [x] Unknown raw channel name in a signal `from` map throws `IllegalArgumentException`
- [x] Empty `signals` map with identity output weights produces pixel-identical output to the input image
- [x] A legacy YAML blob using `{red: 1.0}` / `{blue: 1.0}` per-channel weight keys deserializes into a `RemapChannelsConfig` and produces correct per-pixel routing (backward compat verified by test or deserialization assertion)
- [x] Existing integration test passes with the updated `Map<String, Double>` config API
- [x] New named-signal integration test passes and its reference PNG is committed

### Quality gates

- [x] `RemapChannelWeightsConfig` no longer exists anywhere in the codebase
- [x] Project compiles with no new warnings
- [x] All tests pass

---

## Task 02-signal-transforms

Extend signal extraction with `power` and `linear` transform support. All layers: the core module gains a `SignalTransform` type and applies the transform after the signal weighted sum and before the signal clamp; `SignalConfig` gains an optional `transform` field; `SignalTransformConfig` data class is added to `AstroProcess.kt`; the pipeline dispatch translates `SignalTransformConfig` into `SignalTransform` before calling the core function. The named-signal integration test is updated to use a `power` transform and its reference image is regenerated and visually verified.

### Implementation steps

- [x] Write unit tests in `ImageChannelRemapTest` for: power transform (`value ^ gamma`), linear transform (`scale * value + offset`), post-transform clamp (over-range value → 1.0, under-range value → 0.0), default/absent transform produces same result as no transform
- [x] Run new tests — confirm they fail
- [x] Add `SignalTransform` to the core module: a data class with `type: String`, `gamma: Double = 1.0`, `scale: Double = 1.0`, `offset: Double = 0.0`; implement `applyTransform(value: Double)` or inline the logic
- [x] Update `SignalSpec` to include `transform: SignalTransform? = null`
- [x] Implement transform application in the core function: after the weighted sum and before the clamp, apply `power` as `value.pow(gamma)` or `linear` as `scale * value + offset`; ignore unknown transform types by treating them as no-op (or throw — document the choice)
- [x] Add `SignalTransformConfig(type: String = "", gamma: Double = 1.0, scale: Double = 1.0, offset: Double = 0.0)` data class to `AstroProcess.kt`
- [x] Add `transform: SignalTransformConfig? = null` to `SignalConfig`
- [x] Update the pipeline dispatch to translate `SignalTransformConfig` into `SignalTransform` when building `SignalSpec` objects
- [x] Delete the reference image for the named-signal integration test, update it to use a `power` transform, then regenerate by running the test; open the PNG and visually verify it shows a plausible narrowband output (distinct channel values, not all-black or all-white) before committing
- [x] Run all tests — confirm no regression

### Acceptance criteria

- [x] Power transform with `gamma=2.0` on signal value 0.5 produces 0.25 (± 1e-6)
- [x] Linear transform with `scale=2.0, offset=0.1` on signal value 0.5 produces 1.0 (clamped from 1.1)
- [x] `SignalTransformConfig()` default (scale=1.0, offset=0.0) produces the same pixel values as a signal with no transform field
- [x] A signal with `power` transform referenced in two output channels produces identical transformed values in both channels
- [x] Integration test reference PNG for the named-signal test has been opened and visually confirmed as correct (distinct, non-degenerate channels) per the mandatory visual verification step in `CLAUDE.md`

### Quality gates

- [x] All tests pass with no regression
- [x] No new compiler warnings

---

## Task 03-readme-documentation

Update `README.md` to document the full `signals` block syntax. Add field-level descriptions for `SignalConfig` and `SignalTransformConfig`, list valid `type` values (`power`, `linear`) with their parameters and defaults, note that `linear` with a negative `offset` clips shadow detail, and include at least one concrete narrowband HOO YAML example using `type: power`.

### Implementation steps

- [x] Locate the `remapChannels` step entry in `README.md`
- [x] Add a `signals` subsection documenting: the `signals` map is optional; each entry has a `from` map (raw channel names `red`/`green`/`blue` → weight) and an optional `transform` block; signal names can be used as source keys in the per-output-channel weight maps alongside raw channel names
- [x] Document `SignalTransformConfig` fields: `type` (valid values: `power`, `linear`), `gamma` (default 1.0, used by `power`), `scale` (default 1.0, used by `linear`), `offset` (default 0.0, used by `linear`); include the note about shadow clipping for negative `offset`
- [x] Add a concrete HOO narrowband YAML example: define `ha` and `oiii` signals with appropriate `from` weights, apply `type: power` to `oiii`, route signals into `red`, `green`, `blue` output channels
- [x] Verify the YAML example is syntactically valid and matches the actual config field names

### Acceptance criteria

- [x] `README.md` `remapChannels` section contains field-level documentation for `signals`, `SignalConfig.from`, `SignalConfig.transform`, and all four `SignalTransformConfig` fields with their defaults
- [x] `README.md` contains a complete YAML example using `type: power` in a narrowband HOO palette
- [x] The YAML example uses only field names that exist in the actual config classes (verified by inspection or a smoke deserialization test)
- [x] The `linear` transform note about negative `offset` clipping shadow detail is present

### Quality gates

- [x] No broken Markdown formatting (all code blocks and headers open and close correctly)
- [x] All existing tests continue to pass (README changes are non-code)
