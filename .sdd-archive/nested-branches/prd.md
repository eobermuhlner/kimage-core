# PRD: Nested Branches in the Enhance Pipeline

## Problem Statement

The `branches` field in `enhance` lets users fan out a single stacked image into multiple named output variants (e.g. HOO, Ha, OIII palette mappings). Each branch is flat — it cannot contain further sub-branches. This means a user who wants to apply a common colour-mapping step and then produce several contrast-stretch variants of that mapping must duplicate the colour-mapping step across multiple top-level branches, increasing YAML size and the risk of the branches diverging accidentally.

Additionally, the `{branchName}` token always resolves to the branch's `name` field, with no way to override it — so the output filename and the cache-directory name are always the same string, giving the user no control over what appears in the final output filename.

## Solution

Make `BranchConfig` recursive: a branch can contain its own `steps` and optionally its own `branches` list. Execution follows a tree walk — common enhance steps run first, then each branch's own steps, then each sub-branch's steps. Output files are written only at the leaves of the tree. A new `outputName` field on `BranchConfig` lets users override what the `{branchName}` token resolves to for a given leaf. When `outputName` is absent, the token is built by joining the ancestor branch names with `_`, producing unique filenames automatically.

## User Stories

1. As an astrophotographer, I want a branch to contain its own list of sub-branches, so that I can share common processing steps across related variants without repeating YAML.
2. As an astrophotographer, I want sub-branch steps to execute after their parent branch's steps, so that the processing order matches the nesting depth of the YAML tree.
3. As an astrophotographer, I want output files to be written only at leaf branches, so that I do not receive intermediate output images for parent branches I did not ask for.
4. As an astrophotographer, I want the `{branchName}` token to automatically join ancestor and leaf names with `_` when no `outputName` is set, so that nested branches produce unique filenames without extra configuration.
5. As an astrophotographer, I want to set an explicit `outputName` on any branch, so that I can control the `{branchName}` token value independently of the branch's internal `name`.
6. As an astrophotographer, I want backward compatibility preserved, so that existing YAML files with flat `branches` continue to work without modification.
7. As an astrophotographer, I want cache directories to reflect the nesting path (e.g. `astro-process/enhanced/HOO/Soft/`), so that intermediate cached images from different sub-branches are kept separate and inspectable.
8. As an astrophotographer, I want top-level branches without sub-branches to continue using their `name` as `{branchName}`, so that existing output filenames are not changed.
9. As an astrophotographer, I want to apply a colour-mapping step once in a parent branch and produce multiple contrast-stretch sub-branches from it, so that I can explore multiple looks from the same palette without repeating the palette definition.
10. As an astrophotographer, I want an `outputName` set on an intermediate (non-leaf) branch to have no effect on output filenames, since only leaves write output, so that the field has a clear, unambiguous meaning.
11. As an astrophotographer, I want deeply nested branches (grandparent → parent → child) to produce joined token values like `GrandParent_Parent_Child`, so that filenames remain unique at any depth.
12. As a workflow author, I want the YAML schema for nested branches to be consistent with the existing `enhance.branches` schema, so that I can learn one pattern and apply it everywhere.

## Implementation Decisions

### Modified module: `BranchConfig`

Add two new optional fields:

- `outputName: String?` — when set, this value is used as the `{branchName}` token for all leaf output produced by this branch or its descendants (unless a descendant overrides it with its own `outputName`). Defaults to `null`.
- `branches: MutableList<BranchConfig>?` — recursive list of sub-branches. When non-null and non-empty, this branch is a parent node; when null or empty, it is a leaf. Defaults to `null`.

Both fields default to `null` so that existing YAML files deserialise without change.

### Modified module: branch processing in `AstroProcess`

The current flat loop over `config.enhance.branches` is replaced by a recursive function (e.g. `processBranches`). Its contract:

- Accepts the current image, the accumulated ancestor name path (a list of strings), the current cache-directory base, and the branch list to iterate.
- For each branch: run `processEnhanceSteps` on the branch's own `steps`.
- If the branch has sub-branches: recurse with the updated image and appended name path; do not write output.
- If the branch is a leaf: resolve `{branchName}` (see below), write output, write annotated output.

The recursive function is a private method on `AstroProcess`, keeping the public surface unchanged.

### `{branchName}` token resolution

At the moment of writing output for a leaf branch, `{branchName}` is resolved as follows (evaluated innermost-first up the ancestor chain):

1. If the leaf branch has a non-null `outputName` → use `outputName`.
2. Else if any ancestor branch has a non-null `outputName` → use that ancestor's `outputName` joined with `_` and all descendant names below it.
3. Else → join all ancestor names and the leaf name with `_` (e.g. `HOO_Soft`).

For a single top-level leaf with no `outputName`, the result is just `name` — identical to current behaviour.

### Cache directory structure

The cache directory for a branch at depth > 1 is constructed by resolving each ancestor name as a subdirectory:

```
astro-process/enhanced/<parentName>/<childName>/
```

An empty `name` continues to fall back to `"anonymous"` as today.

### No changes to `EnhanceConfig`

The top-level `enhance.steps` and `enhance.branches` fields remain unchanged. The recursion starts at the `enhance.branches` list; `enhance.steps` is a pre-pass that runs once before any branching begins, exactly as today.

## Testing Decisions

Good tests verify observable external behaviour — the fields that exist on config objects, how the YAML deserialises, and what `{branchName}` value is produced for a given branch tree — not the private traversal logic.

### `AstroProcessConfigTest` (unit, existing file)

- `BranchConfig` has `outputName` defaulting to `null`.
- `BranchConfig` has `branches` defaulting to `null`.
- A nested `BranchConfig` deserialises correctly from YAML (two-level nesting, with and without `outputName`).
- A flat branch YAML (no `branches` field on `BranchConfig`) continues to deserialise without error.

Prior art: the existing `BranchConfig has correct defaults` and `EnhanceConfig has branches and input fields` tests in `AstroProcessConfigTest`.

### `AstroProcessIntegrationTest` (integration, reference-image harness)

Add one integration test using `assertAstroProcess` that exercises a two-level branch tree. This catches the end-to-end wiring: correct cache dirs, correct output filenames, correct `{branchName}` values.

After the first run, open the reference PNG and visually verify it looks correct before committing (per the mandatory visual verification rule in CLAUDE.md).

## Out of Scope

- Output files at intermediate (non-leaf) branches — only leaves write output.
- A configurable join separator — `_` is hardcoded; users who need a different separator set `outputName` explicitly.
- Depth limits — no maximum nesting depth is enforced.
- Changes to `DecomposeConfig`, `MaskedProcessConfig`, or `ExtractStarsConfig` — those use `BranchConfig` internally but their semantics are unaffected by this feature.
- Changes to `README.md` — the branch YAML structure is documented there but no new pipeline steps or parameters are added; only `BranchConfig` gains new optional fields that are straightforward to document in the existing branches section.

## Further Notes

- The `addToHighDynamicRange` mechanism inside `processEnhanceSteps` is self-contained per call; HDR source images accumulate within each branch's own step list and are not shared across branches or sub-branches. No changes needed.
- The `dirty` flag propagates into sub-branch processing the same way it propagates into the current flat branch loop — no special handling required for nesting.
- Workflow YAML files under `src/main/resources/workflows/` (e.g. `osc-narrowband-ha-oiii.yaml`) do not need updating; the new fields are additive and optional.
