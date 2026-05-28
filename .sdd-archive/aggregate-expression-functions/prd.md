# Aggregate & Variadic Functions in Signal Expressions

## Problem Statement

When writing channel-remap expressions, users can already perform per-pixel arithmetic such as
`ha * 0.8 + oiii * 0.2`. However, there is no way to reference an image-wide statistic in an
expression. This makes common image-processing operations — normalizing a channel to its peak, or
performing a full linear stretch — impossible to express directly. Users must pre-compute the
desired scalar outside the pipeline and hard-code it into the YAML config, which is fragile and not
portable across different datasets.

Additionally, the existing `min` and `max` functions accept exactly two arguments, so there is no
concise way to take the minimum or maximum across three or more per-pixel values (e.g.
`min(red, green, blue)`).

## Solution

Extend the expression evaluator with **image-aggregate functions** and **variadic per-pixel
functions**.

Four functions — `min`, `max`, `median`, `avg` — adopt a unified arity-based semantic:

| Call form | Semantic |
|-----------|----------|
| `f(a, b, …)` — 2 or more arguments | Per-pixel: operates on the scalar values of its arguments at the current pixel |
| `f(name)` — exactly 1 argument, which must be a bare variable name | Image aggregate: operates over all pixel values of the named channel or signal, returning a single scalar reused for every pixel |

This enables natural normalization expressions such as:

```
red / max(red)
(ha - min(ha)) / (max(ha) - min(ha))
median(red, green, blue)
avg(ha, oiii)
```

## User Stories

1. As an astrophotographer, I want to write `red / max(red)` in a signal expression so that I can
   normalize the red channel to its peak value without hard-coding that value in the YAML.

2. As an astrophotographer, I want to write `(ha - min(ha)) / (max(ha) - min(ha))` so that I can
   apply a full linear stretch to a narrowband signal in a single expression.

3. As an astrophotographer, I want `max(ha)` to work when `ha` is a computed signal (not just a raw
   channel) so that I can normalize derived signals the same way as raw ones.

4. As an astrophotographer, I want to write `median(red, green, blue)` to get the per-pixel median
   of all three channels, so that I can produce a luminance channel that is robust to outliers.

5. As an astrophotographer, I want to write `avg(ha, oiii)` to get the per-pixel average of two
   signals, so that I have a readable alternative to `(ha + oiii) / 2`.

6. As an astrophotographer, I want to write `min(red, green, blue)` and `max(red, green, blue)` to
   get the per-pixel minimum and maximum across all three channels.

7. As an astrophotographer, I want to write `avg(red)` to obtain the image-wide average of the red
   channel so that I can compute deviations from the mean in expressions.

8. As an astrophotographer, I want to write `median(ha)` to get the image-wide median of a signal
   so that I can subtract the sky background with `ha - median(ha)`.

9. As a developer configuring a remap pipeline, I want a clear error message when I accidentally
   write `max(red + green)` (non-bare-variable aggregate argument) so that I understand the
   restriction at configuration time.

10. As a developer, I want existing two-argument `min(a, b)` and `max(a, b)` expressions to
    continue working unchanged after this change.

## Implementation Decisions

### Arity determines semantic

A function call with **exactly one argument that is a bare variable name** is an image-aggregate
call. A function call with **two or more arguments** is a per-pixel variadic call. Any other
single-argument form (e.g. `max(red + green)`) is rejected at compile time with a descriptive
error.

### Functions added / extended

- `min(a, b, …)` — per-pixel minimum, now variadic (was 2-arg only)
- `max(a, b, …)` — per-pixel maximum, now variadic (was 2-arg only)
- `median(a, b, …)` — per-pixel median, new; even-argument count uses the average of the two
  middle values (standard definition)
- `avg(a, b, …)` — per-pixel arithmetic mean, new
- `min(name)` — image-wide minimum of the named channel/signal
- `max(name)` — image-wide maximum of the named channel/signal
- `median(name)` — image-wide median of the named channel/signal
- `avg(name)` — image-wide mean of the named channel/signal

### Expression evaluator module (`ExpressionEvaluator`)

At **compile time**, single-argument aggregate calls are rewritten. For each call `f(varName)`:

- Validate that the argument is a bare variable reference (not a subexpression). Throw
  `IllegalArgumentException` otherwise.
- Validate that `varName` is a known name. Throw otherwise.
- Substitute the `FuncCall` node with a `Var` node whose name is a mangled internal key (e.g.
  `__agg_max_red`). This keeps `evalNode` entirely per-pixel with no special cases.

`CompiledExpression` gains a new field:

```
requiredAggregates: Map<String, Set<String>>
// funcName -> set of variable names
// e.g. { "max" -> {"red", "ha"}, "min" -> {"ha"} }
```

This field is the contract with the caller: before evaluating any pixel, the caller must supply
values for each `(funcName, varName)` pair using the same mangled key used internally.

Existing `referencedNames` continues to track only non-aggregate variable references (used for
unknown-name validation at the call site).

### Channel-remap module (`ChannelRemap`)

Before the per-pixel loop for each expression signal, `ChannelRemap` reads
`compiledExpression.requiredAggregates` and computes each required scalar from the appropriate
`FloatMatrix` (either from `rawMatrices` or `signalValues`, which is already populated in
topological order). The computed scalars are injected into the `vars` map on every pixel iteration
using the same mangled keys the evaluator expects.

Because signals are computed in topological order, a signal that depends on `max(ha)` can only
appear after `ha`'s matrix is fully built, so no ordering changes are needed.

### Aggregate computation

Image-wide aggregates reuse the existing `Iterable<Double>.min()`, `.max()`, `.median()`, and
`.average()` extension functions from `core.math.MathFunctions` via `Matrix.values()` from
`core.matrix.values.ValueFunctions`.

### Error handling at compile time

- Aggregate argument is not a bare variable → `IllegalArgumentException` at compile time
- Unknown variable name in aggregate argument → caught by existing unknown-name validation
- Single-arg form of a function that is not one of the four aggregate functions → `IllegalArgumentException`

## Testing Decisions

**What makes a good test here:** tests should drive the public API (`compileExpression` /
`CompiledExpression.evaluate`, and `Image.remapChannels`) and assert on observable outputs — returned
`Double` values and output pixel values. Internal node types, mangled variable names, and AST
structure are implementation details and must not be asserted.

### `ExpressionEvaluatorTest` (unit)

Prior art: existing tests in `ExpressionEvaluatorTest` — call `compileExpression` and
`evaluate(vars)` directly, assert `Double` results.

New tests to add:

- Variadic per-pixel `min`, `max`, `median`, `avg` with 3 arguments each
- `median` with an even argument count averages the two middle values
- `avg` of two equal values returns that value
- `requiredAggregates` on a `CompiledExpression` with aggregate calls is correctly populated
- `requiredAggregates` is empty when there are no aggregate calls
- An aggregate call evaluates to the pre-supplied scalar value (caller injects `__agg_*` key)
- Aggregate call with a non-bare-variable argument throws `IllegalArgumentException` at compile time
- Single-arg call on an unknown function throws `IllegalArgumentException`
- Regression: existing `min(a, b)` and `max(a, b)` continue to work

### `ImageChannelRemapTest` (integration)

Prior art: existing tests in `ImageChannelRemapTest` — construct a `MatrixImage`, call
`remapChannels`, assert pixel values via `getPixel`.

New tests to add:

- `max(red)` in an expression equals the known maximum of the red matrix
- `min(red)` in an expression equals the known minimum of the red matrix
- `red / max(red)` normalizes the channel: output maximum equals 1.0
- `(red - min(red)) / (max(red) - min(red))` full-stretch: output min = 0.0, output max = 1.0
- `avg(red)` in an expression equals the known mean of the red matrix
- `median(red)` in an expression equals the known median of the red matrix
- Aggregate over a computed signal (`ha / max(ha)`) normalizes that signal

## Out of Scope

- Aggregate functions over arbitrary sub-expressions (e.g. `max(red + green)`). Only bare
  variable names are supported as aggregate arguments.
- `stddev(name)` or other statistical aggregates beyond `min`, `max`, `median`, `avg`.
- Windowed or regional aggregates (e.g. local neighborhood statistics).
- Exposing aggregate values as named signals in the YAML config rather than inline in expressions.

## Further Notes

The mangled internal key format (e.g. `__agg_max_red`) is an implementation detail of
`ExpressionEvaluator` and is not part of any user-facing API. It should not appear in error
messages shown to users.

The `avg` name was chosen over `average` for brevity in expression strings. This is consistent with
spreadsheet and calculator conventions.

`median` with an odd number of arguments returns the middle element with no averaging, matching
`MathFunctions.medianInplace`.
