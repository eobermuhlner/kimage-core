# PRD: Workflow Templates for the `init` Subcommand

## Problem Statement

The `init` subcommand generates a single default configuration through smart detection of the working directory. As experience with the tool grows, it becomes clear that astrophotography pipelines vary significantly across imaging setups: OSC versus mono cameras, broadband versus narrowband targets, small high-detail objects versus wide-field subjects, and workflows that split stars from nebulosity. A single default config cannot serve all of these well, and users have no in-tool mechanism to start from a configuration that matches their workflow.

## Solution

The `init` subcommand gains a library of named workflow templates. Templates are bundled with the application and extracted to a per-user directory on first use, where users can inspect, edit, copy, and adapt them freely. Running `init` without arguments presents an interactive numbered picker. Running `init <workflow-name>` skips the picker and generates immediately. In both cases, smart detection (bayer pattern, sigmoid midpoint, calibration directories, target name) is applied on top of the chosen template. An `--list` flag shows available workflows without generating a config; `--force` permits overwriting an existing config file.

## User Stories

1. As an OSC broadband imager, I want `init` to generate a config tuned for RGB galaxy and nebula work, so that I do not need to manually edit the stretch and noise parameters from scratch.
2. As an OSC narrowband imager using Ha and OIII filters, I want a dedicated `osc-narrowband-ha-oiii` workflow, so that the initial stretch and channel mapping reflect the dimmer, two-band narrowband signal.
3. As an OSC narrowband imager using Ha, OIII, and SII filters, I want an `osc-narrowband-ha-oiii-sii` workflow, so that I have a starting point for three-band (SHO) palette work.
4. As a mono camera user, I want a `mono-rgb` workflow, so that debayering is disabled by default and the config is ready for pre-separated RGB frames.
5. As a user imaging small, high-detail objects, I want an `osc-small-object` workflow, so that crop and drizzle parameters are included in the generated config.
6. As a user who processes stars and nebulosity separately, I want a `starless` workflow, so that star extraction, separate enhancement, and recombination steps are pre-configured.
7. As a new user running `init` for the first time, I want to see a numbered list of available workflows with a one-line description each, so that I can pick the one that matches my setup without reading documentation first.
8. As a power user, I want to run `init osc-broadband` directly without the interactive picker, so that I can script project setup.
9. As a user, I want `init --list` to print all available workflows and exit without generating a config, so that I can preview options at any time.
10. As a user who has already run `init`, I want `init` to refuse to overwrite my existing config without `--force`, so that I do not accidentally lose manual edits.
11. As a user who intentionally wants to regenerate a config, I want `init osc-broadband --force` to overwrite the existing config, so that I can reset to a template without deleting the file manually.
12. As a user with a non-standard capture setup, I want to copy and edit one of the installed workflow templates, so that I have a documented starting point that I can adapt.
13. As a user, I want the workflow templates extracted to a well-known directory on my machine, so that I can open, read, and modify them in a text editor.
14. As a user, I want the extraction to happen automatically on the first `init` call with a printed note showing the directory, so that I know where to find the files without consulting documentation.
15. As a user who finds certain workflows irrelevant, I want to delete template files from the workflows directory, so that the picker only shows workflows I actually care about.
16. As an advanced user, I want to create my own `.yaml` workflow file in the workflows directory, so that it appears in the picker alongside the built-in ones.
17. As a user, I want smart detection (bayer pattern, sigmoid midpoint, calibration directory names, target name) applied on top of whichever template I choose, so that the generated config reflects my actual files even when starting from a template.
18. As a user, I want the `init --list` output to show the path of the workflows directory, so that I know where to add or edit templates.
19. As a user, I want the generated config to remain a plain, commented YAML file identical in format to a hand-written one, so that I can edit it without understanding any template syntax.
20. As a user, I want each workflow template to contain a `description` field and a `version` field, so that the tool can display descriptions in the picker and warn me about compatibility in future releases.

## Implementation Decisions

### WorkflowRegistry (new module)

A dedicated `WorkflowRegistry` class encapsulates the entire workflow template lifecycle behind a simple interface:

- **User directory resolution**: Resolves the platform-appropriate config directory at runtime — `~/.config/kimage-astro-process/workflows/` on Linux/macOS, `%APPDATA%\kimage-astro-process\workflows\` on Windows — using JVM system properties and environment variables, never hardcoded paths.
- **Seeding**: On first call to any workflow operation, if the user directory does not exist (or is empty), it is created and all embedded resource workflows are extracted into it. This is idempotent: existing files are not overwritten. A single-line message is printed: `Installed N workflow templates to <path>`.
- **Listing**: Scans the user directory for `*.yaml` files, parses the `description:` field from each, and returns an ordered `List<WorkflowEntry>` (name + description). Files are sorted alphabetically.
- **Loading by name**: Locates `<name>.yaml` in the user directory. Returns the raw file text or throws a `WorkflowNotFoundException` with a message pointing the user to `init --list`.
- The class accepts an injectable directory path for testing purposes (constructor parameter with a default that resolves the real platform path).

### Workflow Template YAML Files (new resources)

Six workflow templates are bundled as jar resources under `workflows/`:

| Name | Description |
|---|---|
| `osc-broadband` | OSC camera, broadband RGB targets (galaxies, nebulae) |
| `osc-narrowband-ha-oiii` | OSC camera, two-band narrowband (HOO palette) |
| `osc-narrowband-ha-oiii-sii` | OSC camera, three-band narrowband (SHO palette) |
| `starless` | Separate star/nebulosity processing with recombination |
| `osc-small-object` | OSC camera, small objects — includes crop and drizzle steps |
| `mono-rgb` | Mono camera, pre-debayered RGB or luminance frames |

Each template:
- Is a complete, standalone, self-documenting YAML file with `description:` and `version:` at the top level.
- Contains the same sentinel comment strings used by smart detection (e.g. `# Convert Bayer pattern to RGB (disable if already RGB)`, `# Midpoint of S-curve`) so that `generateSmartConfigText` applies file-specific substitutions correctly.
- Has no composability or inheritance — each is independent.
- The `osc-broadband` template is the direct successor to the `defaultAstroProcessConfigText` constant, with `description` and `version` added.

### ProcessConfig (modified)

Two new optional top-level fields are added:
- `description: String? = null` — one-line human description shown in the picker. Ignored by the pipeline.
- `version: Int = 1` — template format version. Reserved for future compatibility checks; not enforced in this release.

Both fields are deserialized by SnakeYAML automatically. No pipeline logic reads or uses them.

### generateSmartConfigText (modified signature)

The function gains an explicit `templateText: String` parameter, replacing the internal reference to `defaultAstroProcessConfigText`. The caller (the `init` command handler) is responsible for loading the template text via `WorkflowRegistry` and passing it in. All substitution logic and sentinel strings remain unchanged.

### defaultAstroProcessConfigText (deleted)

The constant is removed from `AstroProcess.kt`. Its content (with `description` and `version` added) becomes `osc-broadband.yaml`. The `process` command fallback — used when no `kimage-astro-process.yaml` exists in the current directory — loads the `osc-broadband` template from jar resources directly.

### `init` Command Handler (modified)

The `init` branch in `main()` is extended to handle the following cases, evaluated in order:

1. `--list` flag present → seed workflows directory, print `WorkflowEntry` list with directory path, exit without writing config.
2. Config file already exists and `--force` not present → print error message and exit non-zero.
3. Workflow name argument provided → load named template via `WorkflowRegistry`; if not found, print error listing available names.
4. No workflow name → display interactive numbered picker from `WorkflowRegistry.list()`, read user's numeric choice from stdin.
5. Apply `detectSmartInitConfig()` and `generateSmartConfigText(detection, templateText)`.
6. Write config file, print confirmation.

### Interactive Picker Format

```
Available workflows:
  1. osc-broadband             OSC camera, broadband RGB targets
  2. osc-narrowband-ha-oiii    OSC camera, two-band narrowband (HOO palette)
  ...
Select workflow [1]: 
```

Default is `1` (first entry) if the user presses Enter without typing.

### No Composability

Templates are not composable. Each is a self-contained YAML file. No extends/includes mechanism is implemented.

## Testing Decisions

**What makes a good test here**: tests should assert external observable behaviour — what files are created, what text is returned, what errors are thrown — without inspecting private state or relying on specific internal call sequences. Templates are treated as opaque text; tests do not parse their pipeline semantics.

### WorkflowRegistry

- Test with `@TempDir` injected as the workflows directory.
- On first list/load: verify that the directory is created and populated with the expected filenames.
- On subsequent calls: verify that existing files are not overwritten (idempotent seeding).
- Loading by name: verify correct text is returned for a valid name; verify `WorkflowNotFoundException` for an unknown name.
- Listing: verify all seeded workflows appear with non-empty descriptions; verify user-added files also appear.
- Name resolution: verify exact case-sensitive match; verify `.yaml` extension is not required in the argument.
- Prior art: `SmartInitTest` uses `@TempDir` and constructs file fixtures directly — follow the same pattern.

### generateSmartConfigText

- Existing tests in `SmartInitTest` cover all substitution cases; update them to pass an explicit `templateText` argument (the `osc-broadband` template content) instead of relying on the now-deleted constant.
- No new test cases are needed for the signature change itself.

### ProcessConfig fields

- Add two tests to `AstroProcessConfigTest`: verify that `description` and `version` deserialize correctly from YAML, and that defaults are `null` and `1` respectively.

## Out of Scope

- Composable or inheriting templates.
- An interactive wizard that asks follow-up questions after template selection (e.g. "do you have calibration frames?").
- Prefix or fuzzy matching of workflow names — exact filename match only.
- Mono LRGB combining workflows (separate luminance + colour channels) — deferred until the pipeline has dedicated LRGB support.
- A command to reset a modified template to the bundled original (users can delete and re-run `init --list` to reseed).
- Version enforcement or migration logic — `version` field is reserved but not acted upon in this release.
- Updating `README.md` beyond the `init` command section — each workflow's semantic differences are documented within the template YAML itself.

## Further Notes

- The `osc-broadband` template must preserve all sentinel comment strings that `generateSmartConfigText` targets (e.g. `# Convert Bayer pattern to RGB (disable if already RGB)`, `# Midpoint of S-curve`, `# Enhancement Pipeline`, `title: "Object Name"`). Any future changes to those comments must be reflected in both the template file and the substitution logic in `SmartInit.kt`.
- The narrowband templates (`osc-narrowband-ha-oiii`, `osc-narrowband-ha-oiii-sii`) should use a lower default sigmoid midpoint and include `remapChannels` steps for palette mapping. The exact parameter values should be determined by visual review of the generated output on real narrowband data (per the `AstroProcessIntegrationTest` visual verification requirement in CLAUDE.md).
- The `mono-rgb` template must default `debayer.enabled: false` so that smart detection's debayer substitution (which only flips `true` → `false`) is a no-op for mono inputs.
- The `osc-small-object` template should include a `drizzle` configuration block and a tighter `crop` step to reflect that small-object imaging prioritises resolution over field coverage.
- The `starless` template should include `extractStars` and `removeStars` enhance steps with a `mergeWith` step for recombination.
