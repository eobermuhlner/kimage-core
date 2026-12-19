# Tasks: Nested Branches in the Enhance Pipeline

## Task 01-config-schema

Add `outputName` and `branches` fields to `BranchConfig` so that nested-branch YAML can be deserialized. No execution logic changes in this task — the pipeline still processes only the first level of branches.

The fields are `var outputName: String? = null` and `var branches: MutableList<BranchConfig>? = null`. Both default to `null` so existing YAML files deserialize without change.

> **Note:** `outputName` already exists on `StackSourcesConfig` and `OutputFormatConfig`. Ensure tests reference `BranchConfig` explicitly.

> **Note:** `MaskedProcessConfig` (`insideMask`, `outsideMask`) and `ExtractStarsConfig` (`starsBranch`, `backgroundBranch`) also use `BranchConfig` as field types. After adding the new fields, verify that those execution paths (which are not routed through the enhance `branches` loop) ignore the new fields silently — they should, because those paths access only `name` and `steps`.

### Implementation steps

- [x] Write failing unit tests in `AstroProcessConfigTest`:
  - `BranchConfig` has `outputName` defaulting to `null`
  - `BranchConfig` has `branches` defaulting to `null`
  - Two-level nested branch YAML deserializes correctly (use `Yaml().loadAs(...)` through a root config type, not a Kotlin constructor, to exercise the SnakeYAML mapping path)
  - Flat branch YAML (no `branches` field on `BranchConfig`) continues to deserialize without error
- [x] Run the new tests to confirm they fail
- [x] Add `var outputName: String? = null` and `var branches: MutableList<BranchConfig>? = null` to `BranchConfig`
- [x] Run the new tests to confirm they pass
- [x] Run all tests to confirm no regressions

### Acceptance criteria

- [x] `BranchConfig().outputName == null`
- [x] `BranchConfig().branches == null`
- [x] A YAML string containing a branch with a nested `branches:` list deserializes via `Yaml().loadAs(...)` to a `BranchConfig` with a non-null `branches` list of the expected size
- [x] A YAML string containing only `name` and `steps` (no `branches` field) deserializes to a `BranchConfig` with `branches == null`
- [x] All pre-existing unit tests in `AstroProcessConfigTest` continue to pass

### Quality gates

- [x] No compiler warnings
- [x] All existing tests pass

---

## Task 02-recursive-execution

Replace the flat branch loop in `processAstro` (currently ~lines 1451–1482 of `AstroProcess.kt`) with a private recursive `processBranches` function. Only leaf branches (those with null or empty `branches`) write output. Parent branches run their steps and pass the resulting image to their children. Cache directories reflect nesting depth: `enhanced/<parentName>/<childName>/`.

The `{branchName}` token in this task defaults to joining all ancestor branch names (including the leaf's own name) with `_`. The `outputName` override is added in Task 03.

> **Implementation note:** The existing branch loop is inside a large `processAstro` scope that closes over many local variables (`currentDir`, `infoTokens`, `wcsFile`, `config`, `sourceRegistry`, `dirty`, etc.). The recursive function will need access to all of them — design it as a local function or inner method that closes over the outer scope, rather than a top-level private method with many parameters.

> **Backward-compat detail:** The existing code uses `branch.name.ifEmpty { "anonymous" }` as the cache directory segment when a branch name is empty. Preserve this behaviour for each segment of the path.

> **Leaf definition:** A branch is a leaf when `branch.branches == null || branch.branches!!.isEmpty()`. Both cases write output; only non-empty `branches` trigger recursion.

> **Integration test note:** `assertAstroProcess` reads `outputFiles.first()` non-deterministically when multiple output files exist. Write the integration test for this task with explicit per-branch `outputName` values (set in Task 03's field added in Task 01) or use filenames with a predictable sort order and select by name — do not rely on `.first()` when two leaves are present.

### Implementation steps

- [x] Write a failing integration test in `AstroProcessIntegrationTest` that specifies a two-level branch tree (one parent with two child leaf branches). The test must assert:
  - Exactly the expected leaf output files exist (by name)
  - No output file exists for the parent branch
  - The leaf cache directories exist under `astro-process/enhanced/<parentName>/<leafName>/`
- [x] Run the integration test to confirm it fails
- [x] Extract the flat branch loop into a recursive private function (local or inner) with the signature covering: the current image, the accumulated name path (`List<String>`), and the current cache-directory base
- [x] In the recursive function: run `processEnhanceSteps` on the branch's own `steps`; if `branch.branches` is non-null and non-empty, recurse for each sub-branch with the updated image and appended name path; if leaf, resolve `{branchName}` as `namePath.joinToString("_")`, set it in `infoTokens`, write output via `processOutput` and `processAnnotate`
- [x] Preserve `branch.name.ifEmpty { "anonymous" }` in each path segment
- [x] Run the integration test to confirm it passes
- [x] Run all tests to confirm no regressions

### Acceptance criteria

- [x] A two-level branch tree produces output files only for the two leaf branches — no output for the parent
- [x] The leaf at `HOO → Soft` produces `{branchName}` = `HOO_Soft` in the output filename
- [x] The leaf cache directory for `HOO → Soft` is `astro-process/enhanced/HOO/Soft/`
- [x] A single top-level leaf (no sub-branches) uses its `name` alone as `{branchName}` (backward-compatible with current behaviour)
- [x] A top-level branch cache directory remains `astro-process/enhanced/<name>/` (backward-compatible)
- [x] A branch with an empty `name` uses `"anonymous"` as the cache directory segment
- [x] A leaf with an empty `branches` list (`branches = []` in YAML) is treated as a leaf and writes output
- [x] A deeply nested leaf at depth A → B → C produces `{branchName}` = `A_B_C`
- [x] All pre-existing branch-using integration and unit tests continue to pass

### Quality gates

- [x] No compiler warnings
- [x] All tests pass

---

## Task 03-outputname-token

Implement the `outputName` override in `{branchName}` token resolution. The resolution rule, evaluated at each leaf:

1. If the leaf branch has a non-null `outputName` → use it directly.
2. Else if any ancestor has a non-null `outputName` → use that ancestor's `outputName` concatenated with `_` and all descendant names from that ancestor down to the leaf.
3. Else → join all ancestor and leaf names with `_` (current Task 02 behaviour, unchanged).

For a single top-level flat leaf with no `outputName`, the result is unchanged from Task 02.

**Implementation approach:** Pass `inheritedOutputName: String?` and `inheritedAncestorDepth: Int` (or equivalent) down through each recursive call. When a branch has a non-null `outputName`, reset `inheritedOutputName` to that value and record the depth at which it was set, so descendant names below that point can be appended. At a leaf, apply the three-rule resolution above.

**`outputName` is a literal string** — it is not processed through `replaceTokens` and cannot contain `{token}` placeholders. This keeps the semantics simple and avoids ambiguity.

**Non-leaf `outputName` with no children below it having their own `outputName`:** The ancestor's value becomes the prefix for the join. A non-leaf's `outputName` has no direct effect on output by itself (since non-leaves never write output), but it does influence the token value for all descendant leaves that do not override it.

### Implementation steps

- [x] Write failing unit tests for the `{branchName}` resolution logic covering:
  - Leaf with `outputName = "MyOutput"` → `"MyOutput"` (regardless of ancestor names)
  - Leaf with no `outputName`, parent with `outputName = "Palette"` → `"Palette_<leafName>"`
  - Leaf with no `outputName`, parent with no `outputName`, grandparent with `outputName = "GP"` → `"GP_<parentName>_<leafName>"`
  - Leaf with its own `outputName` overrides a grandparent's `outputName`
  - No `outputName` anywhere → join all names (same as Task 02)
- [x] Write a failing integration test: a leaf branch with `outputName = "MyOutput"` produces an output filename containing `MyOutput`, not the joined branch names
- [x] Run the new tests to confirm they fail
- [x] Implement the `inheritedOutputName` accumulation inside `processBranches`: reset when the current branch has a non-null `outputName`; at a leaf, apply the three-rule resolution
- [x] Confirm that `MaskedProcessConfig`/`ExtractStarsConfig` code paths that use `BranchConfig` are unaffected (they do not call `processBranches`)
- [x] Run all tests to confirm they pass

### Acceptance criteria

- [x] A leaf with `outputName = "MyOutput"` produces `{branchName}` = `"MyOutput"`
- [x] A leaf under a parent with `outputName = "Palette"` (leaf has no `outputName`) produces `"Palette_<leafName>"`
- [x] A leaf under a grandparent with `outputName = "GP"`, parent with no `outputName` (leaf has no `outputName`) produces `"GP_<parentName>_<leafName>"`
- [x] A leaf's own `outputName` takes precedence over any ancestor's `outputName`
- [x] When no `outputName` is set anywhere in the ancestor chain, behaviour is identical to Task 02 (joined names)
- [x] `outputName` values are treated as literal strings and are not token-expanded
- [x] All pre-existing integration and unit tests pass (backward-compatible)

### Quality gates

- [x] No compiler warnings
- [x] All tests pass
