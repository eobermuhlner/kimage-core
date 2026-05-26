package ch.obermuhlner.kimage.core.image.remap

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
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
}
