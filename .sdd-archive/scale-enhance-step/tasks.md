# Tasks: scale-enhance-step

## Task 01-scale-step

Add the `scale` enhance step to the pipeline end-to-end: YAML config class, enum dispatch, execution, and integration tests (TDD: tests first, then implementation).

`ScaleConfig` uses `ch.obermuhlner.kimage.core.matrix.scaling.Scaling` (the real enum with `Nearest`, `Bilinear`, `Bicubic` values — not the image-layer wrapper). The execution branch calls `image.scaleBy(factor, factor, scaling = scaling)` from `core.image.scaling`.

### Implementation steps

- [ ] Write two failing integration tests in `AstroProcessIntegrationTest`: upscale with `factor=2.0`/`Bicubic` and downscale with `factor=0.5`/`Nearest`. Each test asserts the output image dimensions explicitly (`assertEquals(expectedWidth, output.width)` etc.) in addition to calling `assertAstroProcess`
- [ ] Run tests to confirm they fail (step not yet wired)
- [ ] Add `ScaleConfig(factor: Double = 1.0, scaling: Scaling = Scaling.Bicubic)` data class near `RotateConfig`, importing `Scaling` from `ch.obermuhlner.kimage.core.matrix.scaling`
- [ ] Add nullable `var scale: ScaleConfig? = null` to `EnhanceStepConfig`
- [ ] Add `Scale` to `EnhanceStepType` enum and `scale != null -> EnhanceStepType.Scale` to the `type` getter
- [ ] Add `EnhanceStepType.Scale` execution branch calling `image.scaleBy(factor, factor, scaling = scaling)`
- [ ] Run tests to confirm they pass; visually inspect reference images in `test-results/`
- [ ] Commit reference images alongside code changes

### Acceptance criteria

- [ ] Integration test `processAstro applies scale factor 2.0 with Bicubic interpolation` passes and asserts `outputImage.width == inputWidth * 2` and `outputImage.height == inputHeight * 2`
- [ ] Integration test `processAstro applies scale factor 0.5 with Nearest interpolation` passes and asserts `outputImage.width == inputWidth / 2` and `outputImage.height == inputHeight / 2`
- [ ] YAML snippet `enhance: [{scale: {factor: 2.0}}]` deserializes with `scaling` defaulting to `Bicubic` (verified by logging or test assertion)
- [ ] YAML snippet `enhance: [{scale: {factor: 0.5, scaling: Nearest}}]` deserializes correctly
- [ ] Reference images in `test-results/` are committed and visually confirmed to show the correct resizing

### Quality gates

- [ ] `./gradlew build` passes with zero compiler errors
- [ ] `./gradlew test --tests "*.AstroProcessIntegrationTest"` is green

---

## Task 02-scale-step-docs

Document the `scale` enhance step in README.md, following the existing `crop` and `rotate` entries.

### Implementation steps

- [ ] Add a `scale` bullet to the enhance step reference list in README, immediately after `crop`
- [ ] Document `factor` (Double, default `1.0`) and `scaling` (enum, default `Bicubic`, valid values: `Nearest` / `Bilinear` / `Bicubic`)
- [ ] Add a YAML example showing both minimal usage (factor only) and explicit algorithm selection

### Acceptance criteria

- [ ] README enhance step list contains a `**scale**` entry listing `factor` and `scaling` parameters with their types, defaults, and (for `scaling`) all three valid values
- [ ] The YAML example field names match `ScaleConfig` exactly (`factor`, `scaling`)
- [ ] The entry appears after `crop` in the step reference list

### Quality gates

- [ ] `./gradlew build` passes
