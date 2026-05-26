package ch.obermuhlner.kimage.core.image.remap

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SignalDependencyResolverTest {

    @Test
    fun `linear chain a to b to c resolves in dependency order`() {
        val deps = mapOf(
            "a" to emptySet<String>(),
            "b" to setOf("a"),
            "c" to setOf("b"),
        )
        val order = resolveSignalOrder(deps)
        assertTrue(order.indexOf("a") < order.indexOf("b"), "a must come before b")
        assertTrue(order.indexOf("b") < order.indexOf("c"), "b must come before c")
        assertEquals(3, order.size)
    }

    @Test
    fun `diamond shape resolves with d last`() {
        val deps = mapOf(
            "a" to emptySet<String>(),
            "b" to setOf("a"),
            "c" to setOf("a"),
            "d" to setOf("b", "c"),
        )
        val order = resolveSignalOrder(deps)
        assertTrue(order.indexOf("a") < order.indexOf("b"), "a must come before b")
        assertTrue(order.indexOf("a") < order.indexOf("c"), "a must come before c")
        assertTrue(order.indexOf("b") < order.indexOf("d"), "b must come before d")
        assertTrue(order.indexOf("c") < order.indexOf("d"), "c must come before d")
        assertEquals(4, order.size)
    }

    @Test
    fun `cycle between two signals throws IllegalArgumentException naming both`() {
        val deps = mapOf(
            "a" to setOf("b"),
            "b" to setOf("a"),
        )
        val ex = assertThrows(IllegalArgumentException::class.java) {
            resolveSignalOrder(deps)
        }
        assertTrue(ex.message?.contains("a") == true, "Error message should mention 'a'")
        assertTrue(ex.message?.contains("b") == true, "Error message should mention 'b'")
    }

    @Test
    fun `from-based signals with no dependencies can appear anywhere`() {
        val deps = mapOf(
            "from1" to emptySet<String>(),
            "from2" to emptySet<String>(),
            "expr" to setOf("from1", "from2"),
        )
        val order = resolveSignalOrder(deps)
        assertTrue(order.indexOf("from1") < order.indexOf("expr"), "from1 must come before expr")
        assertTrue(order.indexOf("from2") < order.indexOf("expr"), "from2 must come before expr")
        assertEquals(3, order.size)
    }

    @Test
    fun `single signal with no dependencies resolves correctly`() {
        val order = resolveSignalOrder(mapOf("only" to emptySet()))
        assertEquals(listOf("only"), order)
    }

    @Test
    fun `empty dependency map returns empty list`() {
        assertEquals(emptyList<String>(), resolveSignalOrder(emptyMap()))
    }
}
