# Tasks: Synthetic Signal Expressions for `remapChannels`

## Task [01-arithmetic-expression-signals]

Thin tracer bullet: a user writes `expression: "ha * 2.0"` in a `signals:` block, referencing
from-based signals and raw channel names, and gets correct per-pixel output routed into output
channels. Covers the full stack: new expression evaluator → `SignalSpec` / `SignalConfig` field →
pipeline wiring → YAML deserialization → integration test.

### Implementation steps

- [x] Create a `ExpressionEvaluator` in `core/image/remap/` with a hand-rolled recursive descent
      parser and AST evaluator supporting: `+`, `-`, `*`, `/`, unary `-`, parentheses, numeric
      literals (integer and decimal), and variable names.
- [x] Coerce any `NaN` or `Infinity` produced by evaluation to `0.0` before the final [0, 1] clamp.
- [x] Parse the expression once at configuration time (not per-pixel); throw `IllegalArgumentException`
      on syntax error.
- [x] Accept a known-names set at configuration time; throw `IllegalArgumentException` if any variable
      in the expression is not in that set.
- [x] Add `expression: String? = null` to `SignalSpec`; add mutual-exclusion validation
      (`expression` and non-empty `from` both present → `IllegalArgumentException`).
- [x] Add `expression: String? = null` to `SignalConfig`; propagate it through the
      `EnhanceStepType.RemapChannels` config-to-core mapping in `AstroProcess`.
- [x] In `remapChannels`, evaluate expression signals after all `from:`-based signals so that
      expression signals can reference from-based signals by name.
- [x] Write `ExpressionEvaluatorTest` with arithmetic unit tests.
- [x] Extend `ImageChannelRemapTest` with expression-signal tests.
- [x] Extend `AstroProcessConfigTest` with YAML deserialization of `expression:`.
- [x] Add one new test to `AstroProcessIntegrationTest` and visually verify its reference PNG.

### Acceptance criteria

- [x] `expression: "ha * 2.0"` on a 1×1 image where `ha = 0.5` produces `1.0` (clamped from `1.0`).
- [x] `expression: "red * red"` on a 1×1 image where red = 0.6 produces `0.36`.
- [x] `expression: "ha * 2.0"` where `ha` is a `from:`-based signal declared before the expression
      signal evaluates to the correct value, confirming from-based signals are computed first.
- [x] An expression signal routed into a Green output channel produces the correct value in the
      Green channel of the result image.
- [x] `expression` and `from` both non-empty in one `SignalConfig` → `IllegalArgumentException` with
      a message mentioning mutual exclusion, thrown before any pixel work.
- [x] A syntactically invalid expression (e.g., `"ha +"`) → `IllegalArgumentException` thrown at
      parse time (before pixel work).
- [x] An expression referencing an undeclared name (e.g., `"typo * 2"`) →
      `IllegalArgumentException` thrown at validation time (before pixel work).
- [x] `SignalConfig` with only `expression: "ha * 2.0"` deserializes correctly from YAML and
      round-trips to the expected field value.
- [x] All existing `ImageChannelRemapTest` and `AstroProcessIntegrationTest` tests continue to pass
      without modification.

### Quality gates

- [x] `./gradlew build` compiles with zero warnings on the new and modified files.
- [x] `./gradlew test --tests "*.ExpressionEvaluatorTest"` passes.
- [x] `./gradlew test --tests "*.ImageChannelRemapTest"` passes.
- [x] `./gradlew test --tests "*.AstroProcessConfigTest"` passes.
- [x] `./gradlew test --tests "*.AstroProcessIntegrationTest"` passes (all reference images match).

---

## Task [02-expression-math-functions]

Extend the expression evaluator with the full math function library and safe NaN coercion for all
error-producing inputs. Verified end-to-end through a remap test and a new integration test using
the canonical narrowband formula `ha * ha / (oiii + 0.05)`.

### Implementation steps

- [x] Add function call parsing and evaluation to `ExpressionEvaluator` for: `sqrt(x)`, `pow(x, n)`,
      `abs(x)`, `min(x, y)`, `max(x, y)`, `exp(x)`, `log(x)`, `asinh(x)`.
- [x] Add two-arity `clamp(v)` (clamps to [0, 1]) and three-arity `clamp(v, lo, hi)`.
- [x] Ensure NaN/Infinity produced by any function (`sqrt(-1)`, `log(0)`, division by zero) is
      coerced to `0.0` — no exception is thrown at evaluation time.
- [x] Throw `IllegalArgumentException` at parse time for unknown function names.
- [x] Add one test per function to `ExpressionEvaluatorTest` with hand-calculated expected values.
- [x] Add NaN coercion tests to `ExpressionEvaluatorTest`: `sqrt(-1.0)`, `log(0.0)`, `1.0 / 0.0`.
- [x] Add one `ImageChannelRemapTest` case using `sqrt(ha)`.
- [x] Add one `AstroProcessIntegrationTest` case: HOO palette using `s-synthetic: "ha * ha /
      (oiii + 0.05)"` routed into Green; visually verify the reference PNG.

### Acceptance criteria

- [x] `sqrt(0.25)` evaluates to `0.5`.
- [x] `pow(2.0, 3.0)` evaluates to `8.0`.
- [x] `abs(-0.5)` evaluates to `0.5`.
- [x] `min(0.3, 0.7)` evaluates to `0.3`; `max(0.3, 0.7)` evaluates to `0.7`.
- [x] `clamp(1.5)` evaluates to `1.0`; `clamp(-0.5)` evaluates to `0.0`.
- [x] `clamp(0.3, 0.5, 1.0)` evaluates to `0.5`.
- [x] `exp(0.0)` evaluates to `1.0`; `log(1.0)` evaluates to `0.0`; `asinh(0.0)` evaluates to `0.0`.
- [x] `sqrt(-1.0)` evaluates to `0.0` (NaN coerced); `log(0.0)` evaluates to `0.0`
      (-Infinity coerced); `1.0 / 0.0` evaluates to `0.0` (Infinity coerced).
- [x] An unknown function name (e.g., `"foo(x)"`) → `IllegalArgumentException` at parse time.
- [x] `sqrt(ha)` in a remap expression on a 1×1 image where `ha = 0.25` produces `0.5` in the
      output channel.

### Quality gates

- [x] `./gradlew build` compiles with zero warnings.
- [x] `./gradlew test --tests "*.ExpressionEvaluatorTest"` passes.
- [x] `./gradlew test --tests "*.ImageChannelRemapTest"` passes.
- [x] `./gradlew test --tests "*.AstroProcessIntegrationTest"` passes (all reference images match,
      including those generated in Task 01).

---

## Task [03-expression-signal-chaining]

Expression signals can reference other expression signals. A new dependency resolver extracts
referenced signal names from an expression and computes the topological evaluation order across
all signals (from-based and expression-based). Cycles produce a clear error at pipeline start.
Signals may be declared in any order in YAML.

### Implementation steps

- [x] Create a `SignalDependencyResolver` in `core/image/remap/` that, given a map of signal
      names to their dependencies (the set of signal names referenced in their expression),
      returns a topologically sorted list of signal names using depth-first search.
- [x] Cycle detection: if DFS encounters a back-edge, throw `IllegalArgumentException` with a
      message that names the signals involved in the cycle.
- [x] `from:`-based signals contribute no signal-to-signal dependencies (only raw channel names).
- [x] Extend `ExpressionEvaluator` (or add a companion function) to extract the set of variable
      names present in a parsed expression so the resolver can identify signal dependencies.
- [x] In `remapChannels`, replace the existing "expression signals after from-based signals"
      ordering with the full topological order returned by the resolver.
- [x] Add `SignalDependencyResolverTest` (in `src/test/kotlin/ch/obermuhlner/kimage/core/image/remap/`)
      testing: linear chain `a→b→c`, diamond shape with `d` last, cycle throws with both signal
      names in the message, from-based signals treated as having no dependencies.
- [x] Extend `ImageChannelRemapTest`: chained expression (`ratio` → `enhanced`), signals declared
      in reverse dependency order, cycle between two expression signals.
- [x] Extend an existing `AstroProcessIntegrationTest` case to add a second expression signal
      that references the first; visually verify the updated reference PNG.

### Acceptance criteria

- [x] `ratio: "ha / (oiii + 0.05)"` followed by `enhanced: "ratio * ratio"` on a 1×1 image
      produces the hand-calculated value (`(ha / (oiii + 0.05))^2`).
- [x] Declaring `enhanced` before `ratio` in the `signals:` map still produces the correct
      result (topological sort, not declaration order).
- [x] A cycle between two expression signals (`a: "b * 2"`, `b: "a * 2"`) →
      `IllegalArgumentException` at pipeline start with both `a` and `b` mentioned in the
      message.
- [x] A linear chain of three expression signals resolves as `[from-based..., a, b, c]` with
      `a` before `b` and `b` before `c`.
- [x] All existing `ImageChannelRemapTest` tests continue to pass (Task 01 and 02 cases).

### Quality gates

- [x] `./gradlew build` compiles with zero warnings.
- [x] `./gradlew test --tests "*.SignalDependencyResolverTest"` passes.
- [x] `./gradlew test --tests "*.ImageChannelRemapTest"` passes.
- [x] `./gradlew test --tests "*.AstroProcessIntegrationTest"` passes (all reference images match,
      including those generated in Tasks 01 and 02).

---

## Task [04-readme-expression-docs]

Update the `remapChannels` step reference in `README.md` to document the `expression:` field with
a complete narrowband HOO example showing from-based signals, an expression signal, the
`+ epsilon` guard pattern, and a note about using expressions on linear (pre-stretch) data.

### Implementation steps

- [x] Locate the `remapChannels` section in `README.md`.
- [x] Add an `expression:` field description: type (`String`), mutual exclusion with `from:`,
      when it is evaluated (after from-based signals, in dependency order), and the supported
      operator and function set.
- [x] Add a concrete narrowband YAML example: `ha` and `oiii` as `from:`-based signals,
      `s-synthetic` as `expression: "ha * ha / (oiii + 0.05)"`, with `ha` → Red, `s-synthetic`
      → Green, `oiii` → Blue.
- [x] Add a note in the example or prose explaining the `+ 0.05` epsilon guard against division
      by zero in dark sky regions.
- [x] Add a note that expression signals are most meaningful when the data is still linear
      (before stretching), because ratio formulas such as `ha / oiii` behave differently on
      stretched data.

### Acceptance criteria

- [x] `README.md` contains a YAML block with `expression:` that matches the YAML contract from
      the PRD (signals: ha, oiii, s-synthetic; output channels: red, green, blue).
- [x] The `expression:` field entry lists all supported functions by name.
- [x] The `+ epsilon` guard is explicitly mentioned with an example value (e.g., `+ 0.05`).
- [x] A note about linear vs. stretched data appears near the example.
- [x] `./gradlew build` still passes (no source files accidentally broken by README edits).

### Quality gates

- [x] `./gradlew build` passes with no errors.
- [x] The YAML in the README example is syntactically valid (parseable as YAML).
