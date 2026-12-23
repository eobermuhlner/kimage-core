package ch.obermuhlner.kimage.core.image.remap

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ExpressionEvaluatorTest {

    private fun eval(expr: String, vars: Map<String, Double> = emptyMap()): Double {
        return compileExpression(expr, vars.keys).evaluate(vars)
    }

    @Test
    fun `addition produces correct result`() {
        assertEquals(0.7, eval("a + b", mapOf("a" to 0.3, "b" to 0.4)), 1e-9)
    }

    @Test
    fun `subtraction produces correct result`() {
        assertEquals(0.2, eval("a - b", mapOf("a" to 0.5, "b" to 0.3)), 1e-9)
    }

    @Test
    fun `multiplication produces correct result`() {
        assertEquals(0.25, eval("a * b", mapOf("a" to 0.5, "b" to 0.5)), 1e-9)
    }

    @Test
    fun `division produces correct result`() {
        assertEquals(2.0, eval("a / b", mapOf("a" to 1.0, "b" to 0.5)), 1e-9)
    }

    @Test
    fun `operator precedence multiplication before addition`() {
        assertEquals(14.0, eval("2 + 3 * 4"), 1e-9)
    }

    @Test
    fun `operator precedence division before subtraction`() {
        assertEquals(-2.0, eval("2 - 8 / 2"), 1e-9)
    }

    @Test
    fun `parentheses override precedence`() {
        assertEquals(20.0, eval("(2 + 3) * 4"), 1e-9)
    }

    @Test
    fun `unary minus negates value before clamp`() {
        val compiled = compileExpression("-ha", setOf("ha"))
        assertEquals(-0.5, compiled.evaluate(mapOf("ha" to 0.5)), 1e-9)
    }

    @Test
    fun `division by zero produces 0_0 via infinity coercion`() {
        assertEquals(0.0, eval("1.0 / 0.0"), 1e-9)
    }

    @Test
    fun `zero divided by zero produces 0_0 via NaN coercion`() {
        assertEquals(0.0, eval("a / a", mapOf("a" to 0.0)), 1e-9)
    }

    @Test
    fun `integer literal is parsed correctly`() {
        assertEquals(42.0, eval("42"), 1e-9)
    }

    @Test
    fun `decimal literal is parsed correctly`() {
        assertEquals(3.14, eval("3.14"), 1e-9)
    }

    @Test
    fun `nested parentheses are handled correctly`() {
        assertEquals(1.0, eval("((1.0))"), 1e-9)
    }

    @Test
    fun `ha times 2 on value 0_5 produces 1_0`() {
        val compiled = compileExpression("ha * 2.0", setOf("ha"))
        assertEquals(1.0, compiled.evaluate(mapOf("ha" to 0.5)), 1e-9)
    }

    @Test
    fun `epsilon guard formula evaluates correctly`() {
        // ha=0.4, oiii=0.2 -> ha*ha/(oiii+0.05) = 0.16/0.25 = 0.64
        val compiled = compileExpression("ha * ha / (oiii + 0.05)", setOf("ha", "oiii"))
        assertEquals(0.64, compiled.evaluate(mapOf("ha" to 0.4, "oiii" to 0.2)), 1e-6)
    }

    @Test
    fun `malformed expression throws IllegalArgumentException at parse time`() {
        assertThrows(IllegalArgumentException::class.java) {
            compileExpression("red +", setOf("red"))
        }
    }

    @Test
    fun `unknown variable name throws IllegalArgumentException at validation time`() {
        assertThrows(IllegalArgumentException::class.java) {
            compileExpression("typo * 2", setOf("ha"))
        }
    }

    // --- Math function tests ---

    @Test
    fun `sqrt of 0_25 produces 0_5`() {
        assertEquals(0.5, eval("sqrt(0.25)"), 1e-9)
    }

    @Test
    fun `pow of 2_0 and 3_0 produces 8_0`() {
        assertEquals(8.0, eval("pow(2.0, 3.0)"), 1e-9)
    }

    @Test
    fun `abs of negative 0_5 produces 0_5`() {
        assertEquals(0.5, eval("abs(-0.5)"), 1e-9)
    }

    @Test
    fun `min of 0_3 and 0_7 produces 0_3`() {
        assertEquals(0.3, eval("min(0.3, 0.7)"), 1e-9)
    }

    @Test
    fun `max of 0_3 and 0_7 produces 0_7`() {
        assertEquals(0.7, eval("max(0.3, 0.7)"), 1e-9)
    }

    @Test
    fun `clamp of 1_5 produces 1_0`() {
        assertEquals(1.0, eval("clamp(1.5)"), 1e-9)
    }

    @Test
    fun `clamp of negative 0_5 produces 0_0`() {
        assertEquals(0.0, eval("clamp(-0.5)"), 1e-9)
    }

    @Test
    fun `clamp with lo and hi clamps to range`() {
        assertEquals(0.5, eval("clamp(0.3, 0.5, 1.0)"), 1e-9)
    }

    @Test
    fun `exp of 0_0 produces 1_0`() {
        assertEquals(1.0, eval("exp(0.0)"), 1e-9)
    }

    @Test
    fun `log of 1_0 produces 0_0`() {
        assertEquals(0.0, eval("log(1.0)"), 1e-9)
    }

    @Test
    fun `asinh of 0_0 produces 0_0`() {
        assertEquals(0.0, eval("asinh(0.0)"), 1e-9)
    }

    @Test
    fun `sqrt of negative produces 0_0 via NaN coercion`() {
        assertEquals(0.0, eval("sqrt(-1.0)"), 1e-9)
    }

    @Test
    fun `log of zero produces 0_0 via negative infinity coercion`() {
        assertEquals(0.0, eval("log(0.0)"), 1e-9)
    }

    @Test
    fun `unknown function name throws IllegalArgumentException at parse time`() {
        assertThrows(IllegalArgumentException::class.java) {
            compileExpression("foo(x)", setOf("x"))
        }
    }

    // --- Comparison operator tests ---

    @Test
    fun `greater than returns 1_0 when true`() {
        assertEquals(1.0, eval("0.7 > 0.5"), 1e-9)
    }

    @Test
    fun `greater than returns 0_0 when false`() {
        assertEquals(0.0, eval("0.3 > 0.5"), 1e-9)
    }

    @Test
    fun `less than returns 1_0 when true`() {
        assertEquals(1.0, eval("0.3 < 0.5"), 1e-9)
    }

    @Test
    fun `less than returns 0_0 when false`() {
        assertEquals(0.0, eval("0.7 < 0.5"), 1e-9)
    }

    @Test
    fun `greater than or equal returns 1_0 when equal`() {
        assertEquals(1.0, eval("0.5 >= 0.5"), 1e-9)
    }

    @Test
    fun `greater than or equal returns 1_0 when greater`() {
        assertEquals(1.0, eval("0.6 >= 0.5"), 1e-9)
    }

    @Test
    fun `greater than or equal returns 0_0 when less`() {
        assertEquals(0.0, eval("0.4 >= 0.5"), 1e-9)
    }

    @Test
    fun `less than or equal returns 1_0 when equal`() {
        assertEquals(1.0, eval("0.5 <= 0.5"), 1e-9)
    }

    @Test
    fun `less than or equal returns 1_0 when less`() {
        assertEquals(1.0, eval("0.4 <= 0.5"), 1e-9)
    }

    @Test
    fun `less than or equal returns 0_0 when greater`() {
        assertEquals(0.0, eval("0.6 <= 0.5"), 1e-9)
    }

    @Test
    fun `equal returns 1_0 when equal`() {
        assertEquals(1.0, eval("0.5 == 0.5"), 1e-9)
    }

    @Test
    fun `equal returns 0_0 when not equal`() {
        assertEquals(0.0, eval("0.3 == 0.5"), 1e-9)
    }

    @Test
    fun `not equal returns 1_0 when not equal`() {
        assertEquals(1.0, eval("0.3 != 0.5"), 1e-9)
    }

    @Test
    fun `not equal returns 0_0 when equal`() {
        assertEquals(0.0, eval("0.5 != 0.5"), 1e-9)
    }

    @Test
    fun `comparison with variable produces correct result`() {
        assertEquals(1.0, eval("a > 0.5", mapOf("a" to 0.7)), 1e-9)
    }

    // --- iff function tests ---

    @Test
    fun `iff with truthy condition returns true branch`() {
        assertEquals(0.3, eval("iff(1.0, 0.3, 0.7)"), 1e-9)
    }

    @Test
    fun `iff with falsy condition returns false branch`() {
        assertEquals(0.7, eval("iff(0.0, 0.3, 0.7)"), 1e-9)
    }

    @Test
    fun `iff with comparison condition selects true branch when condition is true`() {
        assertEquals(1.0, eval("iff(a > 0.5, 1.0, 0.0)", mapOf("a" to 0.7)), 1e-9)
    }

    @Test
    fun `iff with comparison condition selects false branch when condition is false`() {
        assertEquals(0.0, eval("iff(a > 0.5, 1.0, 0.0)", mapOf("a" to 0.3)), 1e-9)
    }

    @Test
    fun `iff selects expression branch`() {
        assertEquals(0.49, eval("iff(a > 0.5, a * a, 0.0)", mapOf("a" to 0.7)), 1e-9)
    }

    @Test
    fun `iff with variable in both branches produces correct result`() {
        assertEquals(0.3, eval("iff(a >= b, a, b)", mapOf("a" to 0.3, "b" to 0.2)), 1e-9)
    }

    // --- Variadic per-pixel function tests ---

    @Test
    fun `min with three arguments returns smallest`() {
        assertEquals(1.0, eval("min(1.0, 2.0, 3.0)"), 1e-9)
    }

    @Test
    fun `max with three arguments returns largest`() {
        assertEquals(3.0, eval("max(1.0, 2.0, 3.0)"), 1e-9)
    }

    @Test
    fun `median with three arguments returns middle value`() {
        assertEquals(2.0, eval("median(1.0, 2.0, 3.0)"), 1e-9)
    }

    @Test
    fun `median with two arguments averages both values`() {
        assertEquals(1.5, eval("median(1.0, 2.0)"), 1e-9)
    }

    @Test
    fun `avg with three arguments returns arithmetic mean`() {
        assertEquals(0.4, eval("avg(0.2, 0.4, 0.6)"), 1e-9)
    }

    @Test
    fun `avg with two equal arguments returns that value`() {
        assertEquals(0.7, eval("avg(0.7, 0.7)"), 1e-9)
    }

    @Test
    fun `median with one bare-variable argument creates aggregate not error`() {
        // Single bare-var form is now an image-wide aggregate (Task 02 supersedes Task 01 restriction)
        val compiled = compileExpression("median(x)", setOf("x"))
        assertEquals(mapOf("median" to setOf("x")), compiled.requiredAggregates)
    }

    @Test
    fun `avg with one bare-variable argument creates aggregate not error`() {
        val compiled = compileExpression("avg(x)", setOf("x"))
        assertEquals(mapOf("avg" to setOf("x")), compiled.requiredAggregates)
    }

    @Test
    fun `p99 and p999 with one bare-variable argument create aggregates`() {
        val compiled = compileExpression("p999(x) - p99(y)", setOf("x", "y"))
        assertEquals(mapOf("p999" to setOf("x"), "p99" to setOf("y")), compiled.requiredAggregates)
    }

    @Test
    fun `existing two-arg min still works`() {
        assertEquals(0.3, eval("min(0.3, 0.7)"), 1e-9)
    }

    @Test
    fun `existing two-arg max still works`() {
        assertEquals(0.7, eval("max(0.3, 0.7)"), 1e-9)
    }

    // --- Aggregate single-arg function tests ---

    @Test
    fun `requiredAggregates is populated for single aggregate call`() {
        val compiled = compileExpression("max(red)", setOf("red"))
        assertEquals(mapOf("max" to setOf("red")), compiled.requiredAggregates)
    }

    @Test
    fun `requiredAggregates merges same function with two different vars into one set`() {
        val compiled = compileExpression("min(ha) + min(oiii)", setOf("ha", "oiii"))
        assertEquals(mapOf("min" to setOf("ha", "oiii")), compiled.requiredAggregates)
    }

    @Test
    fun `requiredAggregates contains separate entries for different functions`() {
        val compiled = compileExpression("min(ha) + max(ha)", setOf("ha"))
        assertEquals(mapOf("min" to setOf("ha"), "max" to setOf("ha")), compiled.requiredAggregates)
    }

    @Test
    fun `requiredAggregates is empty when no aggregate calls`() {
        val compiled = compileExpression("red * green", setOf("red", "green"))
        assertTrue(compiled.requiredAggregates.isEmpty())
    }

    @Test
    fun `aggregate call evaluates using pre-injected scalar`() {
        val compiled = compileExpression("max(red)", setOf("red"))
        val vars = mutableMapOf<String, Double>()
        for ((funcName, varNames) in compiled.requiredAggregates) {
            for (varName in varNames) {
                vars["__agg_${funcName}_${varName}"] = 0.75
            }
        }
        assertEquals(0.75, compiled.evaluate(vars), 1e-9)
    }

    @Test
    fun `referencedNames is empty for aggregate-only expression`() {
        val compiled = compileExpression("max(red)", setOf("red"))
        assertTrue(compiled.referencedNames.isEmpty())
    }

    @Test
    fun `requiredAggregates populated for avg single-arg`() {
        val compiled = compileExpression("avg(red)", setOf("red"))
        assertEquals(mapOf("avg" to setOf("red")), compiled.requiredAggregates)
    }

    @Test
    fun `requiredAggregates populated for median single-arg`() {
        val compiled = compileExpression("median(ha)", setOf("ha"))
        assertEquals(mapOf("median" to setOf("ha")), compiled.requiredAggregates)
    }

    @Test
    fun `compileExpression with non-bare-variable aggregate argument throws`() {
        assertThrows(IllegalArgumentException::class.java) {
            compileExpression("max(red + green)", setOf("red", "green"))
        }
    }

    @Test
    fun `non-bare-variable aggregate error message does not contain mangled key`() {
        val ex = assertThrows(IllegalArgumentException::class.java) {
            compileExpression("max(red + green)", setOf("red", "green"))
        }
        assertFalse(ex.message?.contains("__agg_") == true)
    }

    @Test
    fun `single-arg sqrt is not treated as aggregate`() {
        assertEquals(0.5, eval("sqrt(0.25)"), 1e-9)
    }
}
