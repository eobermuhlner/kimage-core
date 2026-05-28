# Tasks: Aggregate & Variadic Functions in Signal Expressions

## Task [01-variadic-per-pixel-functions]

Make `min` and `max` accept 2 or more arguments (currently 2-arg only), and add new per-pixel
`median` and `avg` functions (also 2+ args). These are purely per-pixel operations — no image-wide
aggregation. The slice cuts through the expression parser, function evaluator, and integration
tests.

The `clamp` function in `ExpressionEvaluator` already demonstrates the pattern for variable-arity
function handling (an `if (args.size == ...)` branch in the `FuncCall` evaluation block) — use it
as the model.

Minimum-arity rule: `median` and `avg` require at least 2 arguments. Calls with fewer than 2
arguments throw `IllegalArgumentException` at compile time. (`min` and `max` retain their existing
2-arg minimum.)

Even-argument `median` returns the arithmetic mean of the two middle values (standard definition).

### Implementation steps

- [x] Write failing unit tests in `ExpressionEvaluatorTest` covering: variadic `min`, `max`,
      `median`, `avg` with 3 arguments; `median` with 2 arguments (even-count averaging); `avg`
      with 2 equal arguments; 1-argument `median`/`avg` throws `IllegalArgumentException`; existing
      2-arg `min(a, b)` and `max(a, b)` still pass
- [x] Write failing integration test in `ImageChannelRemapTest` using a `median(red, green, blue)`
      expression on a small deterministic image, asserting pixel values with `assertEquals` (no
      reference image — pure arithmetic)
- [x] Register `median` and `avg` in the set of known function names inside `ExpressionEvaluator`
      so that the parser does not reject them as unknown functions
- [x] Extend `min` and `max` to accept 2 or more arguments (reduce over the argument list)
- [x] Add per-pixel `median`: sort arguments, return middle value for odd count, average of two
      middle values for even count
- [x] Add per-pixel `avg`: arithmetic mean of all arguments
- [x] Confirm all tests pass with no regressions

### Acceptance criteria

- [x] `min(1.0, 2.0, 3.0)` evaluates to `1.0`
- [x] `max(1.0, 2.0, 3.0)` evaluates to `3.0`
- [x] `median(1.0, 2.0, 3.0)` evaluates to `2.0`
- [x] `median(1.0, 2.0)` evaluates to `1.5` (even count: average of the two middle values)
- [x] `avg(0.2, 0.4, 0.6)` evaluates to `0.4`
- [x] `avg(x, x)` evaluates to `x` for any `x`
- [x] `median(x)` and `avg(x)` throw `IllegalArgumentException` at compile time (< 2 args)
- [x] Existing 2-arg `min(a, b)` and `max(a, b)` unit tests continue to pass unchanged
- [x] Integration test: `remapChannels` with `median(red, green, blue)` on a 1×1 pixel image with
      known channel values produces the correct per-pixel median value (verified by `assertEquals`,
      not a reference image)

### Quality gates

- [x] No compiler warnings introduced
- [x] All pre-existing `ExpressionEvaluatorTest` and `ImageChannelRemapTest` tests pass


## Task [02-aggregate-single-arg-functions]

Add image-wide aggregate `min(name)`, `max(name)`, `median(name)`, `avg(name)` where the single
argument must be a bare channel or signal name. The slice cuts through: compile-time AST rewriting
in the expression evaluator, a new `requiredAggregates` contract on `CompiledExpression`, aggregate
scalar computation in `ChannelRemap` before the per-pixel loop, and integration tests.

**Disambiguation rule (central design invariant):** Inside `compileExpression`, when processing a
`FuncCall` node for one of `{min, max, median, avg}` with exactly one argument:
- If the argument is a bare `Node.Var` → rewrite to aggregate: replace the `FuncCall` with a
  `Node.Var` whose name is the mangled key `__agg_<funcName>_<varName>`, and add `funcName →
  varName` to `requiredAggregates`.
- If the argument is any other node shape → throw `IllegalArgumentException` at compile time with a
  message describing the restriction (e.g. `"Aggregate argument to max() must be a bare variable
  name, not a sub-expression"`). The error message must not contain the mangled key format.
- Two-or-more-argument calls are always per-pixel (from Task 01) and bypass this check entirely.

`CompiledExpression` gains a new field:
```
requiredAggregates: Map<String, Set<String>>
// funcName -> set of variable names
// e.g. { "max" -> {"red", "ha"}, "min" -> {"ha", "oiii"} }
```

When the same function aggregates multiple variables (e.g. `min(ha) + min(oiii)`), both names
appear in the same set: `"min" → {"ha", "oiii"}`.

`referencedNames` continues to track only non-aggregate variable references.

In `ChannelRemap`, before the per-pixel loop for each expression signal:
1. Read `compiledExpression.requiredAggregates`.
2. For each `(funcName, varName)` pair, look up the full matrix for `varName` from `rawMatrices`
   or from `signalValues` (which is populated in topological order, so the source matrix is
   guaranteed to be complete at this point).
3. Compute the aggregate scalar using `Matrix.values()` and the corresponding `MathFunctions`
   extension (`min`, `max`, `median`, `average`).
4. Inject the scalar into `vars` under the mangled key `__agg_<funcName>_<varName>` before every
   pixel iteration.

**Ordering guarantee:** Because signals are computed in topological order, any signal that
references `max(ha)` necessarily appears after `ha`'s matrix is fully built. No changes to
`resolveSignalOrder` are required, but an explicit implementation step covers this.

### Implementation steps

- [x] Write failing unit tests in `ExpressionEvaluatorTest` covering:
      `requiredAggregates` is populated correctly for a single aggregate call;
      `requiredAggregates` is populated for `min(ha) + min(oiii)` (same func, two vars → one set);
      `requiredAggregates` is empty when there are no aggregate calls;
      evaluating an expression with a pre-injected mangled key returns the expected scalar;
      `compileExpression("max(red + green)", ...)` throws `IllegalArgumentException` at compile
      time;
      single-arg call on a non-aggregate function name (e.g. `sqrt(red)`) is unaffected
- [x] Write failing integration tests in `ImageChannelRemapTest` covering:
      `red / max(red)` normalizes the channel so the output maximum equals `1.0`;
      `(ha - min(ha)) / (max(ha) - min(ha))` produces output where min = `0.0` and max = `1.0`;
      `avg(red)` in an expression equals the arithmetic mean of the red matrix;
      `median(ha)` where `ha` is a computed (expression-based) signal correctly aggregates that
      signal's matrix
- [x] Add `requiredAggregates: Map<String, Set<String>>` field to `CompiledExpression`
- [x] Implement the disambiguation rule inside `compileExpression`: detect single-arg calls for the
      four aggregate functions, rewrite to mangled `Node.Var`, populate `requiredAggregates`; throw
      on non-bare-variable single-arg forms (user-facing error message only, no mangled key)
- [x] Ensure `compileExpression` unknown-variable error paths never surface `__agg_*` key names;
      replace any such path with a message referencing the original expression form
- [x] In `ChannelRemap`, before the per-pixel loop for each expression signal, read
      `requiredAggregates`, compute each scalar from the appropriate matrix (raw or signal —
      guaranteed complete due to topological order), and inject it into `vars` under the mangled key
- [x] Add an explicit assertion or comment that aggregate scalars are computed after the source
      signal matrix is fully evaluated and before the per-pixel loop of the referencing signal
- [x] Confirm all tests pass with no regressions

### Acceptance criteria

- [x] `compileExpression("max(red)", {"red"})` yields `requiredAggregates == {"max" -> {"red"}}`
- [x] `compileExpression("min(ha) + max(ha)", {"ha"})` yields
      `requiredAggregates == {"min" -> {"ha"}, "max" -> {"ha"}}`
- [x] `compileExpression("min(ha) + min(oiii)", {"ha", "oiii"})` yields
      `requiredAggregates == {"min" -> {"ha", "oiii"}}` (set-union for same function, two vars)
- [x] `compileExpression("avg(red)", {"red"})` yields
      `requiredAggregates == {"avg" -> {"red"}}`; no aggregate calls → `requiredAggregates` is
      empty
- [x] Evaluating a compiled `max(red)` expression after injecting the scalar via the mangled key
      returns that exact scalar value
- [x] `compileExpression("max(red + green)", {"red", "green"})` throws `IllegalArgumentException`
      at compile time; the exception message does not contain `__agg_`
- [x] `remapChannels` with `red / max(red)` produces an output channel whose maximum pixel value
      equals `1.0`
- [x] `remapChannels` with `(ha - min(ha)) / (max(ha) - min(ha))` produces an output channel
      whose minimum pixel value is `0.0` and maximum is `1.0`
- [x] `remapChannels` with `avg(red)` in an expression evaluates to the arithmetic mean of the red
      matrix (verified by constructing an image with a known pixel distribution)
- [x] `remapChannels` with `median(ha)` where `ha` is a computed signal correctly produces the
      image-wide median of that computed signal's matrix

### Quality gates

- [x] The mangled key format `__agg_*` does not appear in any user-facing exception message
- [x] `referencedNames` on a compiled aggregate-only expression is empty (aggregates are not
      counted as per-pixel variable references)
- [x] No compiler warnings introduced
- [x] All pre-existing `ExpressionEvaluatorTest` and `ImageChannelRemapTest` tests pass
