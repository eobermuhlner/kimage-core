# PRD: Synthetic Signal Expressions for `remapChannels`

## Problem Statement

The `remapChannels` enhance step lets astrophotographers define named signals as weighted mixes of raw input channels (e.g. `oiii = 0.7*green + 0.3*blue`) and route those signals into output channels. However, many useful narrowband processing techniques require *combining* those signals non-linearly — for example, computing a ratio image (`ha / oiii`), a squared signal (`ha * ha`), or a PixelMath-style formula (`ha * ha / (oiii + 0.05)`). These cannot be expressed as a weighted sum, so users are forced to pre-compute intermediate images outside the pipeline or accept suboptimal results.

## Solution

Extend each entry in the `signals:` block of `remapChannels` to optionally carry an `expression:` string field — a free-form mathematical formula that is evaluated per pixel. The formula can reference raw channel names (`red`, `green`, `blue`) and any previously defined (including other expression-based) signals by name. Signals defined with `expression:` are evaluated after all `from:`-based signals in topologically sorted dependency order. The result is clamped to [0, 1] and flows into the existing output channel weight maps alongside all other signals.

Existing YAML configurations continue to work unchanged — `expression:` is purely additive.

## User Stories

1. As an astrophotographer, I want to write `expression: "ha * ha / (oiii + 0.05)"` in a signal definition, so that I can compute a ratio image of two named signals without leaving the pipeline.
2. As an astrophotographer, I want to reference raw channel names (`red`, `green`, `blue`) directly in an expression, so that I can write `red * red / (green + 0.05)` without first defining a trivial single-channel signal.
3. As an astrophotographer, I want to reference other expression-based signals in an expression, so that I can chain computations like `ratio: "ha / (oiii + 0.05)"` followed by `enhanced: "ratio * ratio"`.
4. As an astrophotographer, I want the signals to be evaluated in correct dependency order regardless of the order I declare them in YAML, so that I do not have to manually order my signal definitions.
5. As an astrophotographer, I want a clear error at pipeline start if my signal expressions form a cycle, so that I am not left with a silent hang or corrupted output.
6. As an astrophotographer, I want a clear error at pipeline start if my expression references an undeclared name, so that typos in signal names do not silently produce black output.
7. As an astrophotographer, I want a clear syntax error message at pipeline start when my expression is malformed, so that I can fix it before waiting for a full pipeline run.
8. As an astrophotographer, I want division by zero or `sqrt` of a negative value to produce `0.0` (clamped) rather than crashing, so that ratio formulas work safely in dark pixel regions where signal values are 0.
9. As an astrophotographer, I want to use `sqrt`, `pow`, `abs`, `min`, `max`, `clamp`, `exp`, `log`, and `asinh` in my expressions, so that I can replicate common PixelMath stretching and ratio formulas without workarounds.
10. As an astrophotographer, I want `clamp(value)` as shorthand for `clamp(value, 0, 1)`, so that I can guard a sub-expression without specifying explicit bounds.
11. As an astrophotographer, I want to mix `from:`-based signals and expression-based signals freely in the same `signals:` block, so that I can use whichever form is most readable for each signal.
12. As an astrophotographer, I want my existing `remapChannels` YAML (with `from:` and `transform:`) to continue working without modification, so that upgrading the pipeline does not break my current configurations.
13. As an astrophotographer, I want the `expression:` field and `from:` field to be mutually exclusive with a clear error, so that I do not accidentally produce an ambiguous signal definition.
14. As an astrophotographer, I want expression-based signals to still be usable as keys in output channel weight maps, so that I can route a computed signal into Red, Green, or Blue with a weight just like any other signal.
15. As an astrophotographer, I want the `remapChannels` README entry to document `expression:` with a concrete narrowband example, so that I can learn the syntax without reading source code.
16. As a pipeline developer, I want the expression parser and evaluator encapsulated in the core `ChannelRemap` module with a clean interface, so that it can be tested in isolation from the config and pipeline wiring.
17. As a pipeline developer, I want signal dependency resolution encapsulated in its own function, so that cycle detection and topological ordering can be tested independently.

## Implementation Decisions

### Module 1: Expression Evaluator (new, in `core/image/remap/`)

A self-contained hand-rolled recursive descent parser and AST evaluator. No new library dependencies.

Supported grammar:
- Arithmetic operators: `+`, `-`, `*`, `/` with standard precedence; unary `-`
- Parenthesised sub-expressions
- Numeric literals (integer and decimal)
- Variable names (identifier tokens resolved at evaluation time)
- Function calls: `sqrt(x)`, `pow(x, n)`, `abs(x)`, `min(x, y)`, `max(x, y)`, `clamp(x)` (→ [0,1]), `clamp(x, lo, hi)`, `exp(x)`, `log(x)`, `asinh(x)`

The evaluator accepts a `Map<String, Double>` of variable values. Variables are the union of raw channel names (`red`, `green`, `blue`) and all declared signal names.

**Arithmetic error handling:** `NaN` or `Infinity` produced by any operation (division by zero, `sqrt` of negative, `log(0)`) is silently coerced to `0.0` before the final [0, 1] clamp. No per-pixel logging.

**Parse-time validation:** The expression is parsed once at pipeline start (when `remapChannels` is called for the first time on a given config). A syntax error throws `IllegalArgumentException` immediately. Unknown variable names are detected at parse time if the variable set is known; for `remapChannels`, the full namespace is known before pixel work begins, so name errors also throw at startup.

### Module 2: Signal Dependency Resolution (new, in `core/image/remap/`)

A function that takes the full `Map<String, SignalSpec>` and returns a topologically sorted list of signal names (dependencies before dependents). Internally uses depth-first search. A cycle throws `IllegalArgumentException` with a message naming the cycle. `from:`-based signals have no signal dependencies; expression-based signals' dependencies are the set of signal names referenced in their expression.

### Module 3: `ChannelRemap.kt` extension (modify existing)

`SignalSpec` gains one new nullable field:

```kotlin
data class SignalSpec(
    val from: Map<String, Double> = emptyMap(),
    val transform: SignalTransform? = null,
    val expression: String? = null,   // mutually exclusive with from + transform
)
```

`remapChannels(signals, outputWeights)` is updated to:
1. Validate mutual exclusion (`expression` and `from` both non-empty → `IllegalArgumentException`).
2. Collect all variable names used by expression signals and validate against the known namespace (raw channels + all signal names).
3. Compute topological order of all signals via the dependency resolver.
4. Evaluate signals in that order. For `from:`-based signals: existing weighted-sum + transform logic. For expression-based signals: evaluate the parsed AST with the current raw channel values and already-computed signal values as the variable map.
5. Output channel mixing is unchanged.

### Module 4: Config layer (`AstroProcess.kt`, modify existing)

`SignalConfig` gains one new nullable field:

```kotlin
data class SignalConfig(
    var from: Map<String, Double> = emptyMap(),
    var transform: SignalTransformConfig? = null,
    var expression: String? = null,
)
```

The mapping from `SignalConfig` to `SignalSpec` (in the `EnhanceStepType.RemapChannels` branch) propagates `expression`. Mutual-exclusion validation is delegated to the core layer.

### Module 5: README update

The `remapChannels` step reference entry is updated with:
- An `expression:` field description
- A concrete narrowband example showing `ha` and `oiii` as `from:`-based signals, `s-synthetic` as an expression signal, and the three output channel routings.

### YAML contract (prototype-derived)

```yaml
remapChannels:
  signals:
    ha:
      from:
        red: 1.0
    oiii:
      from:
        green: 0.7
        blue: 0.3
    s-synthetic:
      expression: "ha * ha / (oiii + 0.05)"
  red:
    ha: 1.0
  green:
    s-synthetic: 1.0
  blue:
    oiii: 1.0
```

## Testing Decisions

**What makes a good test here:** test externally observable pixel values produced by `remapChannels` or by the evaluator directly — not internal AST node types or parser state. Use 1×1 or 3×3 synthetic images so expected values can be calculated by hand. For visual/reference scenarios use `assertReferenceImage`.

### Expression Evaluator unit tests (new file, `ExpressionEvaluatorTest`)

Prior art: none — this is a new module. Tests use direct calls to the evaluator function with a known variable map.

- Each arithmetic operator produces the correct result
- Operator precedence: `2 + 3 * 4 = 14`, not `20`
- Unary minus: `-ha` where `ha = 0.5` → `-0.5` (before clamp)
- Parentheses override precedence
- Each function (`sqrt`, `pow`, `abs`, `min`, `max`, `clamp`, `clamp(v,lo,hi)`, `exp`, `log`, `asinh`) produces the correct value for a hand-calculated input
- Division by zero produces `0.0` (NaN coercion)
- `sqrt` of negative produces `0.0`
- `log(0)` produces `0.0`
- Malformed expression throws `IllegalArgumentException` at parse time
- Unknown variable name in expression throws `IllegalArgumentException` at validation time

### Topological sort unit tests (new, within expression evaluator or separate helper test)

- Linear chain `a → b → c` resolves to `[a, b, c]`
- Diamond `a → b, a → c, b → d, c → d` resolves with `d` last
- Cycle `a → b → a` throws `IllegalArgumentException`
- `from:`-based signals have no signal dependencies and may appear anywhere

### `ImageChannelRemapTest` extensions (extend existing)

Prior art: the existing named-signal tests in `ImageChannelRemapTest`.

- Expression `"ha * ha / (oiii + 0.05)"` on a 1×1 image produces the hand-calculated value
- Expression referencing a raw channel name directly (`"red * red"`) produces the correct value
- Expression signal referenced in multiple output channels produces identical values in each
- Expression signal referencing another expression signal produces the correct chained result
- Expression signal declared before its dependency in the `signals` map still evaluates correctly (topological sort)
- Cycle between two expression signals throws `IllegalArgumentException`
- Expression with a syntax error throws `IllegalArgumentException`
- Expression referencing an undeclared name throws `IllegalArgumentException`
- `expression:` and `from:` both set throws `IllegalArgumentException`
- HOO palette using an expression signal: `assertReferenceImage` (visual correctness)

### `AstroProcessConfigTest` extensions (extend existing)

Prior art: `RemapChannelsConfig deserializes signals block from YAML`.

- `SignalConfig` with `expression:` field deserializes correctly from YAML
- `SignalConfig` with both `expression:` and `from:` deserializes without error (validation is deferred to the core layer, not the config deserializer)

### `AstroProcessIntegrationTest` (extend existing)

Prior art: `processAstro runs with enhance using remapChannels with named signals`.

One test: `processAstro runs with enhance using remapChannels with expression signal`. Configures a `RemapChannelsConfig` with `ha` and `oiii` as `from:`-based signals and `s-synthetic` as an expression signal, routes `s-synthetic` into Green. Uses `assertAstroProcess`. After first run, visually verify the reference PNG before committing.

## Out of Scope

- Signal chaining in `from:` maps (a `from:`-based signal referencing another signal — only raw channels are valid `from:` sources)
- Ternary or conditional operators in expressions
- String interpolation or multi-line expressions
- Per-signal normalization (normalizing weights to sum to 1.0)
- Channels other than Red, Green, Blue as variables (Gray, Luminance, etc.)
- Negative weights in `from:` maps or output weight maps
- UI or config-wizard support for constructing expression strings
- A general scripting or loop construct

## Further Notes

- Expression signals are most meaningful when data is still linear (before stretching). Ratio formulas like `ha / oiii` behave very differently on stretched vs. linear data.
- The `+ epsilon` pattern in denominators (e.g. `oiii + 0.05`) is the standard guard against division by zero in dark sky regions. It should be documented in the README example.
- `transform:` remains valid and unchanged for `from:`-based signals. Users who prefer the structured form for simple transforms (e.g. `type: power, gamma: 1.2`) need not switch to expressions.
- `exp`, `log`, and `asinh` in the expression evaluator make the `sigmoid` and `asinh` `transform:` types redundant for expression-based signals, but `transform:` is kept as a convenience shorthand and for backward compatibility.
