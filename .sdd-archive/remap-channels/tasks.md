# Tasks: remapChannels Enhance Step

## Task 01-remapchannels-pipeline

Full vertical slice delivering the `remapChannels` enhance step end-to-end: from the core remap math through config data classes, pipeline dispatch, and pixel-verified test outputs. After this task, an astrophotographer can configure `remapChannels` in Kotlin (and therefore YAML) and receive a transformed image.

The core function applies a 3×3 linear mix encoded as nine explicit `Double` parameters, clamps results per-pixel per-channel to [0.0, 1.0], and returns a new `MatrixImage` without mutating the receiver. Config types from the design session:

```
RemapChannelWeightsConfig(red: Double = 0.0, green: Double = 0.0, blue: Double = 0.0)

RemapChannelsConfig(
  red:   RemapChannelWeightsConfig = RemapChannelWeightsConfig(red = 1.0),
  green: RemapChannelWeightsConfig = RemapChannelWeightsConfig(green = 1.0),
  blue:  RemapChannelWeightsConfig = RemapChannelWeightsConfig(blue = 1.0),
)
```

### Implementation steps

- [x] Write `ImageChannelRemapTest` with four failing test cases (identity, swap, Ha+Oiii, clamp) — run to confirm all four fail
- [x] Create `core.image.remap.ChannelRemap.kt` with the 9-parameter extension function following the copy/apply structural pattern from `core.image.whitebalance.Whitebalance.kt` — run tests to confirm they pass
- [x] Add failing config test assertions to `AstroProcessConfigTest` (type mapping and defaults) — run to confirm they fail
- [x] Add `RemapChannelWeightsConfig` and `RemapChannelsConfig` data classes, `RemapChannels` to `EnhanceStepType`, the nullable `remapChannels` field in `EnhanceStepConfig`, and the mapping in the `type` getter — run config tests to confirm they pass
- [x] Add failing integration test `processAstro runs with enhance using remapChannels` to `AstroProcessIntegrationTest` using Ha+Oiii weights — run to confirm it fails
- [x] Add dispatch branch in the enhance `when` block that reads `remapChannels!!` config and delegates to the core extension function — run integration test to confirm it passes and reference PNGs are generated
- [x] Visually inspect all generated reference PNGs before committing

### Acceptance criteria

- [x] Identity mapping (`RemapChannelsConfig()` defaults) produces pixel-identical output to input — `assertReferenceImage` passes on second run
- [x] Red↔Green channel swap produces the expected reference image — `assertReferenceImage` passes on second run after visual inspection confirms the swap is correct
- [x] Blue-to-both-Green-and-Blue (Ha+Oiii) mapping produces the expected reference image — `assertReferenceImage` passes on second run after visual inspection confirms correct channel mapping
- [x] A weight of 2.0 on a channel with pixel value 0.8 produces 1.0 in output (not 1.6) — verified by explicit pixel assertion or `assertReferenceImage` clamp test case
- [x] `EnhanceStepConfig(remapChannels = RemapChannelsConfig()).type == EnhanceStepType.RemapChannels` — asserted in `AstroProcessConfigTest`
- [x] `RemapChannelsConfig().red.red == 1.0`, `RemapChannelsConfig().green.green == 1.0`, `RemapChannelsConfig().blue.blue == 1.0`, and all six cross-weights equal `0.0` — asserted in `AstroProcessConfigTest`
- [x] Integration test `processAstro runs with enhance using remapChannels` passes pixel-for-pixel on second run after the reference PNG has been visually inspected and confirmed correct

### Quality gates

- [x] `./gradlew test --tests "*.ImageChannelRemapTest"` exits 0 with no failures
- [x] `./gradlew test --tests "*.AstroProcessConfigTest"` exits 0 with no failures
- [x] `./gradlew test --tests "*.AstroProcessIntegrationTest.processAstro runs with enhance using remapChannels"` exits 0 with no failures
- [x] `./gradlew build` produces no compiler warnings in new or modified files

---

## Task 02-readme-documentation

Add the `remapChannels` section to `README.md` under the enhance steps reference, making the step discoverable and applicable to end users without reading source code. Depends on Task 01 (implementation must exist and be verified before documenting).

### Implementation steps

- [x] Add a `remapChannels` subsection to the enhance steps reference in `README.md`
- [x] Document the three output-channel sub-keys (`red`, `green`, `blue`) each with three weight fields (`red`, `green`, `blue`) and their default values
- [x] Include the Ha+Oiii worked example YAML matching the PRD's snippet (only `green.blue: 1.0` and `blue.blue: 1.0` set; Red channel left at default)
- [x] Note that default weights form the identity matrix (safe/non-destructive pass-through) and that output values are clamped to [0.0, 1.0]

### Acceptance criteria

- [x] README has a `remapChannels` subsection under the enhance steps reference with all nine weight field names and their default values documented
- [x] README includes a Ha+Oiii worked YAML example with only `green.blue: 1.0` and `blue.blue: 1.0` set, matching the PRD's snippet
- [x] README states that omitting a channel's config block leaves it at its identity default (safe/non-destructive)
- [x] README states that output values are clamped to [0.0, 1.0]

### Quality gates

- [x] The YAML snippet in the README is syntactically valid (parseable by any YAML linter or by pasting into `kimage-astro-process.yaml` and running `./gradlew run` without a parse error)
- [x] If a table of contents exists in `README.md`, the new section heading is listed and the anchor resolves correctly (no ToC exists — gate satisfied by absence)
