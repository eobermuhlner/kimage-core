# CLAUDE.md

## Git Safety (MANDATORY)

**NEVER run destructive git commands without explicit user confirmation.** This includes but is not limited to:
- `git checkout -- .` or `git checkout <file>`
- `git reset --hard` or `git reset`
- `git clean -fd`
- `git stash drop`
- Any git command that modifies or discards uncommitted changes

When in doubt, ASK the user first.

## Git Commits

Write simple, concise commit messages. Do not mention agentic coding tools (Claude Code, OpenCode, etc.) in commit messages or co-author lines.

## Test-Driven Development (MANDATORY)

**You MUST write tests before touching production code.** This is not optional.

For every code modification task:
1. Write a failing test that captures the expected behavior
2. Run the test to confirm it fails
3. Implement the minimum code to make it pass
4. Run the test to confirm it passes
5. Run all tests to ensure no regression

**Bug fix example:**
```
# 1. Write failing test first
fun testDivisionByZero() {
    assertFails { smoothstep(1.0, 1.0, 0.5) }  # x0 == x1 should not crash
}

# 2. Run test -> FAILS

# 3. Fix code
fun smoothstep(x0: Double, x1: Double, a: Double): Double {
    if (x0 == x1) return 0.0
    ...
}

# 4. Run test -> PASSES
```

For image-processing changes, use `AbstractImageProcessingTest.assertReferenceImage` — run once to generate the reference, then subsequent runs verify against it. Delete the reference file when intentionally changing output.

**If you fix code without a prior failing test, I will reject it.**

## Build & Test

Gradle project, Kotlin 2.0 targeting JVM 17.

```sh
./gradlew build                       # Compile + tests + jar
./gradlew test                        # Run all tests (JUnit Platform)
./gradlew test --tests "ch.obermuhlner.kimage.image.stack.ImageStackTest"
./gradlew test --tests "*.ImageStackTest.stackMedian"
./gradlew run                         # Runs the astro-process CLI (mainClass AstroProcessKt)
./gradlew installDist                 # Produces build/install/kimage-astro-process/bin/kimage-astro-process
```

Tests depending on `AbstractImageProcessingTest` read from `test-input/` and write/compare reference images under `test-results/<classFqn>/<method>/`. If a reference file is missing it is written on first run; subsequent runs compare against it.

**`AstroProcessIntegrationTest` visual verification (MANDATORY):** Tests in this class use `assertAstroProcess`, which stores the output as a reference image on first run and only verifies pixel-for-pixel identity on subsequent runs. This means the reference image for a new test is whatever the first run produced — it does **not** prove the feature is visually correct. After adding or changing a test in `AstroProcessIntegrationTest`, you **must** open the reference PNG in `test-results/` and visually confirm that the output looks as expected before committing.

### Reference Image Management

Reference images in `test-results/` are committed to git alongside code changes:

1. **New tests**: First run generates the reference file automatically
2. **Intentional output changes**: Delete the old reference before running tests:
   ```sh
   rm test-results/<path>/<name>.png
   ./gradlew test --tests "<TestClass>"
   ```
3. **Code fix (same output expected)**: If test fails unexpectedly, investigate the diff before regenerating
4. **Always commit**: Include updated reference images in the same commit as the code change

Reference images are binary PNG files stored in git - commit them to preserve the expected output for future test runs.

## End-User CLI

Application name: `kimage-astro-process` (entry point `ch.obermuhlner.kimage.astro.process.AstroProcessKt`). Commands: `init`, `process`, `config`, `stars`, `vignette`, `archive`, `version`. Reads `kimage-astro-process.yaml` from the current directory; `init` writes `defaultAstroProcessConfigText`. `README.md` is the entry page for users; the guides in `docs/*.md` are the authoritative documentation for pipeline semantics and parameter ranges: `configuration.md`, `enhancement-steps.md`, `variants-and-sources.md`, `multi-night.md`, `mosaic.md`, `annotation.md`, `frame-quality.md`, `commands.md`.

**Whenever the processing of the `kimage-astro-process.yaml` configuration is modified (added/changed/removed steps, parameters, or semantics), you MUST update the matching guide in `docs/` (and `README.md` if it mentions the setting) to reflect the changes.** `DocumentationTest` checks that all examples are valid and all links exist.

## Versioning (MANDATORY)

The program and `kimage-astro-process.yaml` share one semantic version: the first entry of `src/main/resources/version-history.yaml` (Gradle reads it from there). A configuration with an older major version is refused and the changes since then are printed.

Add a new entry at the top, in the same commit as the change:

| Bump | When |
|---|---|
| Major | A config key, enum value or step is removed, renamed, changes its type or meaning; **a default value changes**; a new setting is active by default and changes the result |
| Minor | A new optional key, enum value, step or command; an algorithm change with visibly different output (e.g. you regenerate a reference image) |
| Patch | Bug fix without config change and without visibly different output |

Pure refactorings, tests and documentation need no new version.

- Each change is one sentence for the user: name the full config key, say what changed and **what to do** (e.g. "Set it to true to keep the old behaviour").
- Never edit or remove entries that are already committed.
- `ConfigSchemaTest` fails if config keys, types or defaults change without a new version. It cannot check the bump level, nor detect changed meaning or algorithms: decide those with the table above. It rewrites `src/test/resources/config-schema.txt` for a new version; commit that file too. Never delete it just to make the test pass.
- After a major bump, review the bundled `src/main/resources/workflows/*.yaml`, set their `version`, and update the `version` in the examples of `README.md` and `docs/*.md`.
- Whenever a bundled workflow changes, first append the SHA-256 (LF line endings) of its previously committed text to `src/main/resources/workflow-history.txt`, so that unedited installed copies are updated.

## Architecture

Two package roots under `ch.obermuhlner.kimage`:

- `core/` — reusable image and matrix infrastructure. No astrophotography specifics.
- `astro/` — astrophotography workflow built on top of `core/`.

### Core abstractions

- `core.image.Image` (interface) — width/height + ordered `channels: List<Channel>`. All pixel operations route through `getPixel(x, y, channel)` / `setPixel`. Convenience conversions between RGB / HSB / YUV / Gray / Luminance live directly on the interface.
- `core.image.MatrixImage` (`AbstractImage` subclass) — the standard implementation. One `Matrix` per channel, indexed by `image[Channel.Red]`. Most pipeline code constructs `MatrixImage(w, h, Channel.Red to m1, Channel.Green to m2, ...)` or `MatrixImage(red, green, blue)`.
- `core.matrix.Matrix` (interface) — `rows`/`cols`, flat `get(index)` / `get(row, col)`, in-place and copying arithmetic operators, `crop()` (returns a `CroppedMatrix` view), `transpose`, `applyEach`. The matmul `operator fun times` uses a blocked algorithm — do not "simplify" it back to the triple loop, that variant is preserved as `timesSlow`.
- `core.matrix.FloatMatrix` vs `DoubleMatrix` — `FloatMatrix` is the default (memory-efficient for large astro frames); `DoubleMatrix` exists for numerical work that needs the extra precision (e.g. `linearalgebra/Invert`, `Determinant`). The `Matrix` interface exposes doubles regardless of storage — conversions happen in `get`/`set`.
- `core.huge.MultiDimensionalFloatArray` / `HugeMultiDimensionalFloatArray` — backs stacking of many large frames without OOMing.

Cross-cutting conventions worth noting when editing:

- Matrices use `(row, col)` indexing; images use `(x, y)`. `image[channel]` returns a matrix whose rows==height, cols==width — be deliberate about the transposition when you bridge the two (see `core.matrix.values.asXY` / `MatrixXY`).
- `Channel` is an enum; `AbstractImage` caches a per-channel index lookup, so channel lookup is O(1).
- I/O is centralized in `core.image.io.ImageReader` / `ImageWriter`. Dispatches on extension: `fit`/`fits` via nom-tam-fits, `json` and `dimg` via internal formats, everything else via `javax.imageio`.

### Astro pipeline

`astro.process.AstroProcess` in `AstroProcess.kt` is the orchestrator. Read the top of that file to understand the shape of the config tree — the YAML is deserialized directly into the nested `ProcessConfig` / `*Config` data classes via SnakeYAML, so field names in YAML must match Kotlin property names.

Pipeline stages, each reading from the previous stage's output directory:

1. **Calibrate** (`astro.align.CalibrationImage.processCalibrationImages`) — bias/dark/darkflat/flat master frames, then apply to lights.
2. **Align** (`astro.align.AlignStars`) — `findStars` → quad feature matching → `calculateTransformationMatrix` → `applyTransformationToImage`.
3. **Stack** (`core.image.stack.Stack`) — `StackAlgorithm` enum picks median / average / sigma-clip / winsorize / smart-max etc.
4. **Enhance** — ordered list of `EnhanceStepConfig`s; each step has exactly one non-null sub-config (`crop`, `sigmoid`, `reduceNoise`, …) which `EnhanceStepConfig.type` resolves to an `EnhanceStepType`. Steps flagged `addToHighDynamicRange` are captured for the later `highDynamicRange` combine step.
5. **Annotate** (`astro.annotate.*`) — optional WCS-aware decoration using `DeepSkyObjects` (backed by `src/main/resources/NGC.csv`) and `AnnotateZoom`.
6. **Output** — one or more image extensions + token-based filename templating (`outputName: "{targetName}_{stackedCount}x{exposureTime}"`).

The pipeline is resumable: each stage skips work whose output files already exist. Deleting an intermediate directory (`astro-process/aligned`, etc.) forces re-run of that stage onward. A `dirty` flag propagates forward when an earlier stage regenerated outputs, invalidating caches downstream.

`astro.SimpleAstro` is a scratchpad `main` with hardcoded paths used for local experimentation — not part of the shipped CLI.

## Working in this codebase

- Prefer `MatrixImage` construction via the `(red, green, blue)` or `(width, height, channels, matrixFunc)` constructors over manually looping to fill pixels.
- `core.image.values.values()` / `core.matrix.values.values()` give a `DoubleArray`-like view for statistics (`median`, `stddev`, `sigmaClip`) in `core.math`.
- When adding a new enhance step: add a `*Config` data class, add a nullable field to `EnhanceStepConfig`, extend `EnhanceStepType`, extend the `type` getter, and wire the execution branch in `AstroProcess.processAstro`.
- Tests live under two roots: `src/test/kotlin/ch/obermuhlner/kimage/core/` mirrors core unit tests, `src/test/kotlin/ch/obermuhlner/kimage/image/` and `.../astro/` cover image-processing behavior via the reference-image harness.
