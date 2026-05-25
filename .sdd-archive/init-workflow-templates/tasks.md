# Tasks: Workflow Templates for the `init` Subcommand

## Task 01-processconfig-description-version

Add optional `description` and `version` top-level fields to `ProcessConfig` to carry template metadata. These fields are ignored by the pipeline; they exist solely so workflow YAML files can embed a human-readable label and a format version that the picker and registry can surface.

### Implementation steps

- [x] Add `description: String? = null` to `ProcessConfig` data class
- [x] Add `version: Int = 1` to `ProcessConfig` data class
- [x] Add test to `AstroProcessConfigTest`: YAML with `description: "My workflow"` and `version: 2` deserializes correctly
- [x] Add test to `AstroProcessConfigTest`: YAML without those fields deserializes to `description == null` and `version == 1`

### Acceptance criteria

- [x] `ProcessConfig` parsed from YAML containing `description: "My workflow"` has `description == "My workflow"`
- [x] `ProcessConfig` parsed from YAML containing `version: 2` has `version == 2`
- [x] `ProcessConfig` parsed from minimal YAML (fields absent) has `description == null` and `version == 1`
- [x] No pipeline execution logic (calibrate, align, stack, enhance, annotate, output) reads or branches on `description` or `version`

### Quality gates

- [x] No compiler warnings in modified files
- [x] All pre-existing `AstroProcessConfigTest` tests still pass

---

## Task 02-workflow-registry-and-templates

Create `WorkflowRegistry` — a class that seeds, lists, and loads named YAML workflow templates — and bundle all six workflow templates as jar resources. No CLI changes in this task.

`WorkflowRegistry.list()` extracts the `description:` value directly from the raw YAML text (a simple line-prefix scan) rather than full `ProcessConfig` deserialization, keeping the registry decoupled from the pipeline model.

### Implementation steps

- [x] Create `WorkflowEntry(name: String, description: String)` data class
- [x] Create `WorkflowNotFoundException(name: String)` with a message that includes the `init --list` hint
- [x] Create `WorkflowRegistry(workflowsDir: Path = platformWorkflowsDir())` where `platformWorkflowsDir()` resolves `~/.config/kimage-astro-process/workflows/` on Linux/macOS and `%APPDATA%\kimage-astro-process\workflows\` on Windows using JVM system properties and env vars
- [x] Implement seeding: on first registry operation, if the user dir is absent or empty, extract all `workflows/*.yaml` classpath resources into it; print `"Installed N workflow templates to <path>"`; never overwrite existing files
- [x] Implement `list(): List<WorkflowEntry>`: scan user dir for `*.yaml`, extract `description:` from each file's text (first line matching `^description:\s*(.+)$`), return `WorkflowEntry` list sorted alphabetically by name
- [x] Implement `load(name: String): String`: return text of `<name>.yaml` from user dir; throw `WorkflowNotFoundException` if absent
- [x] Implement `companion object { fun loadFromClasspath(name: String): String }` that reads `workflows/<name>.yaml` directly from jar resources — used by the process-command fallback without touching the user dir
- [x] Create `src/main/resources/workflows/osc-broadband.yaml`: full content of current `defaultAstroProcessConfigText` with `description: "OSC camera, broadband RGB targets (galaxies, nebulae)"` and `version: 1` added at top; all smart-detection sentinel strings preserved
- [x] Create `src/main/resources/workflows/osc-narrowband-ha-oiii.yaml`: broadband template adapted for two-band narrowband — lower default sigmoid midpoint, `remapChannels` steps for HOO palette; `description:` and `version: 1` at top
- [x] Create `src/main/resources/workflows/osc-narrowband-ha-oiii-sii.yaml`: three-band narrowband (SHO palette); `description:` and `version: 1` at top
- [x] Create `src/main/resources/workflows/osc-small-object.yaml`: includes `drizzle` config block and tighter `crop` step; `description:` and `version: 1` at top
- [x] Create `src/main/resources/workflows/starless.yaml`: includes `extractStars`, `removeStars`, and `mergeWith` enhance steps; `description:` and `version: 1` at top
- [x] Create `src/main/resources/workflows/mono-rgb.yaml`: `debayer: {enabled: false}` with sentinel comment preserved; `description:` and `version: 1` at top
- [x] Write `WorkflowRegistryTest` using `@TempDir` injected as the workflows directory, following the `SmartInitTest` pattern
- [ ] Run `AstroProcessIntegrationTest` for narrowband, starless, and small-object templates; visually confirm reference images in `test-results/` look correct before committing

### Acceptance criteria

- [x] `WorkflowRegistry.list()` on an empty temp dir seeds exactly 6 files and returns 6 `WorkflowEntry` values, each with a non-empty `description`
- [x] Seeding is idempotent: place a custom comment at the end of one seeded file, call `list()` a second time, verify that file's custom comment is still present and `list()` still returns 6 entries
- [x] `WorkflowRegistry.load("osc-broadband")` returns text containing all of: `"enabled: true               # Convert Bayer pattern to RGB (disable if already RGB)"`, `"bayerPattern: RGGB"`, `"inputImageExtension: fit"`, and `"# Enhancement Pipeline"`
- [x] `WorkflowRegistry.load("mono-rgb")` returns text whose debayer section contains `enabled: false` (with the sentinel comment intact)
- [x] Each of the 6 bundled YAML templates parses without exception via `Yaml().loadAs(text, ProcessConfig::class.java)`
- [x] `WorkflowRegistry.load("unknown")` throws `WorkflowNotFoundException` whose message contains the string `"--list"`
- [x] A user-created `custom.yaml` placed in the temp dir (with a `description:` line) appears in `list()` results
- [x] `list()` results are in alphabetical order: `mono-rgb`, `osc-broadband`, `osc-narrowband-ha-oiii`, `osc-narrowband-ha-oiii-sii`, `osc-small-object`, `starless`
- [x] `WorkflowRegistry.loadFromClasspath("osc-broadband")` returns the same text as `WorkflowRegistry(tempDir).load("osc-broadband")` after seeding

### Quality gates

- [x] No compiler warnings in new files
- [x] `./gradlew build` succeeds
- [x] `WorkflowNotFoundException` message is actionable (caller can act on the `--list` hint without reading source code)

---

## Task 03-smartinit-signature-migration

Change `generateSmartConfigText` to accept an explicit `templateText` parameter; wire the `init` command handler to load the osc-broadband template via `WorkflowRegistry`; wire the process-command fallback to use `WorkflowRegistry.loadFromClasspath`; delete `defaultAstroProcessConfigText`.

### Implementation steps

- [x] Change `SmartInit.kt` signature: `fun generateSmartConfigText(detection: SmartInitDetection, templateText: String): String`
- [x] Update `init` command handler: instantiate `WorkflowRegistry()`, call `load("osc-broadband")`, pass result as `templateText`
- [x] Update process-command missing-config fallback: call `WorkflowRegistry.loadFromClasspath("osc-broadband")` and pass to `generateSmartConfigText` — use `loadFromClasspath` here (not the user-dir registry) so the fallback works before any seeding has occurred
- [x] Update all call sites in `SmartInitTest` to pass osc-broadband template text as the explicit argument; load it from `WorkflowRegistry.loadFromClasspath("osc-broadband")`
- [x] Delete the `defaultAstroProcessConfigText` constant from `AstroProcess.kt`

### Acceptance criteria

- [x] All pre-existing `SmartInitTest` tests pass without any logic change — only the call-site signature is updated
- [x] `./gradlew build` succeeds and `grep -r "defaultAstroProcessConfigText"` returns no matches
- [x] Running `init` in an empty temp directory produces `kimage-astro-process.yaml` containing `inputImageExtension: fit`, `enabled: true` (debayer), `bayerPattern: RGGB`, and sigmoid midpoint `0.01` — identical to what `generateSmartConfigText(defaultDetection(), loadFromClasspath("osc-broadband"))` returns when called directly
- [x] Running the `process` subcommand in a directory without `kimage-astro-process.yaml` reaches the pipeline execution step without throwing an exception (config loads from classpath osc-broadband template)

### Quality gates

- [x] No compiler warnings
- [x] `./gradlew build` succeeds

---

## Task 04-init-list-flag

Add `--list` to the `init` subcommand: print all available workflows with descriptions and the workflows directory path, then exit without writing any config file.

### Implementation steps

- [x] Parse `--list` flag in the `init` argument handling block, evaluated before any file-existence check
- [x] When `--list` is present: instantiate `WorkflowRegistry()` (triggers seeding on first run), call `list()`, print formatted table and directory path line, return without writing config
- [x] Output format: `"Available workflows:"` header, one row per workflow with name left-padded to a fixed width and description following, blank line, `"Workflow templates directory: <path>"` footer
- [x] `--force` present alongside `--list` is silently ignored; `--list` behaviour is unchanged
- [x] Write a test that captures stdout and verifies the list and path appear when `--list` is passed to the init handler

### Acceptance criteria

- [x] `init --list` output contains all 6 workflow names (`mono-rgb`, `osc-broadband`, `osc-narrowband-ha-oiii`, `osc-narrowband-ha-oiii-sii`, `osc-small-object`, `starless`) and their non-empty descriptions
- [x] `init --list` output contains the workflows directory path string
- [x] No `kimage-astro-process.yaml` is created when `--list` is passed, regardless of whether one already exists
- [x] `init --list --force` behaves identically to `init --list`
- [x] Workflow names appear in alphabetical order in the output

### Quality gates

- [x] No compiler warnings
- [x] `./gradlew build` succeeds

---

## Task 05-init-named-workflow-and-force

Add a positional workflow-name argument to `init` that loads a specific template; add `--force` to allow overwriting an existing config; refuse to overwrite without `--force`. Update `README.md` to document the new `init` interface.

### Implementation steps

- [x] Parse optional positional workflow name arg and `--force` flag in the `init` block
- [x] Evaluate in order: (1) config file exists and `--force` absent → print error `"Config file already exists. Use --force to overwrite."`, exit non-zero; (2) name provided → `WorkflowRegistry().load(name)`, on `WorkflowNotFoundException` print error mentioning `init --list`, exit non-zero; (3) name absent → load `osc-broadband` as default (picker is added in Task 06)
- [x] Apply `detectSmartInitConfig()` and `generateSmartConfigText(detection, templateText)` on the loaded template, write config, print confirmation
- [x] Write tests: existing-config-no-force refuses and exits non-zero; existing-config-with-force overwrites; unknown-name error message contains `--list`; `init osc-broadband` produces config with broadband sentinel strings; `init mono-rgb` in empty dir produces config with `enabled: false` in debayer section (the mono-rgb template's `enabled: false` with sentinel comment is not matched by the smart-detection substitution that searches for `enabled: true`, leaving it unchanged)
- [x] Update `README.md` init command section to document: workflow name argument, `--force` flag, `--list` flag, and the six available workflow names

### Acceptance criteria

- [x] `init osc-broadband` writes a config containing `"# Convert Bayer pattern to RGB (disable if already RGB)"` and `"bayerPattern: RGGB"`
- [x] `init mono-rgb` (in an empty directory) writes a config whose debayer section contains `enabled: false`
- [x] `init` when `kimage-astro-process.yaml` already exists exits non-zero and prints an error; the existing file is unchanged
- [x] `init --force` when config already exists overwrites the file with fresh osc-broadband content
- [x] `init no-such-workflow` exits non-zero and the error output contains `"--list"`
- [x] `README.md` documents all three new flags (`<workflow-name>`, `--force`, `--list`) under the `init` command section

### Quality gates

- [x] Exit code is non-zero on all error paths (file-exists-no-force, unknown-name)
- [x] No compiler warnings
- [x] `./gradlew build` succeeds

---

## Task 06-init-interactive-picker

When `init` is called with no workflow name argument, display a numbered picker of available workflows, read the user's choice from stdin, and default to the first entry (alphabetically `mono-rgb`) on blank input.

### Implementation steps

- [x] Extract the stdin reading into an injectable `reader: BufferedReader = System.in.bufferedReader()` parameter on the init handler (or a helper function) so tests can pass a `StringReader`
- [x] When no workflow name is provided (and no `--list`): call `WorkflowRegistry().list()`, print numbered picker matching PRD format (`"Available workflows:"` header, padded `N. name   description` rows, `"Select workflow [1]: "` prompt)
- [x] Read one line; blank/empty input selects entry 1; a valid integer in range selects that entry; out-of-range or non-numeric input prints error and exits non-zero
- [x] Load the selected template, apply smart detection, write config
- [x] Write tests using `StringReader`: blank input selects entry 1 (`mono-rgb`); `"2\n"` selects entry 2 (`osc-broadband`); `"99\n"` exits non-zero; `"1\n"` produces config with mono-rgb debayer=false content

### Acceptance criteria

- [x] No-arg `init` with stdin `"\n"` writes a config based on the alphabetically first workflow (`mono-rgb`) — debayer section contains `enabled: false`
- [x] No-arg `init` with stdin `"2\n"` writes a config based on the second workflow (`osc-broadband`) — config contains broadband sentinel strings
- [x] Out-of-range input (e.g. `"99\n"`) exits non-zero with an error message
- [x] Non-numeric input (e.g. `"abc\n"`) exits non-zero with an error message
- [x] Picker output contains `"Select workflow [1]: "` prompt (matching PRD format)
- [x] Selected template's smart-detection substitutions are applied in the written config

### Quality gates

- [x] Stdin is injectable (no hardcoded `System.in`) enabling unit tests without spawning a subprocess
- [x] No compiler warnings
- [x] `./gradlew build` succeeds
