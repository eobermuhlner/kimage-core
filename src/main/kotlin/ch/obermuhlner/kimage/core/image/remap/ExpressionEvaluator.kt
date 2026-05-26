package ch.obermuhlner.kimage.core.image.remap

private val KNOWN_FUNCTIONS = setOf("sqrt", "pow", "abs", "min", "max", "clamp", "exp", "log", "asinh")

private sealed class Node {
    data class Num(val value: Double) : Node()
    data class Var(val name: String) : Node()
    data class Neg(val expr: Node) : Node()
    data class BinOp(val op: Char, val left: Node, val right: Node) : Node()
    data class FuncCall(val name: String, val args: List<Node>) : Node()
}

class CompiledExpression(
    private val evaluator: (Map<String, Double>) -> Double,
    val referencedNames: Set<String>,
) {
    fun evaluate(vars: Map<String, Double>): Double = evaluator(vars)
}

private fun evalNode(node: Node, vars: Map<String, Double>): Double = when (node) {
    is Node.Num -> node.value
    is Node.Var -> vars[node.name] ?: error("Unresolved variable: ${node.name}")
    is Node.Neg -> -evalNode(node.expr, vars)
    is Node.BinOp -> {
        val l = evalNode(node.left, vars)
        val r = evalNode(node.right, vars)
        when (node.op) {
            '+' -> l + r
            '-' -> l - r
            '*' -> l * r
            '/' -> l / r
            else -> error("Unknown operator: ${node.op}")
        }
    }
    is Node.FuncCall -> {
        val args = node.args.map { evalNode(it, vars) }
        when (node.name) {
            "sqrt" -> Math.sqrt(args[0])
            "pow" -> Math.pow(args[0], args[1])
            "abs" -> Math.abs(args[0])
            "min" -> minOf(args[0], args[1])
            "max" -> maxOf(args[0], args[1])
            "clamp" -> if (args.size == 1) args[0].coerceIn(0.0, 1.0) else args[0].coerceIn(args[1], args[2])
            "exp" -> Math.exp(args[0])
            "log" -> Math.log(args[0])
            "asinh" -> Math.log(args[0] + Math.sqrt(args[0] * args[0] + 1.0))
            else -> error("Unknown function: ${node.name}")
        }
    }
}

private fun collectVarNames(node: Node): Set<String> = when (node) {
    is Node.Num -> emptySet()
    is Node.Var -> setOf(node.name)
    is Node.Neg -> collectVarNames(node.expr)
    is Node.BinOp -> collectVarNames(node.left) + collectVarNames(node.right)
    is Node.FuncCall -> node.args.flatMap { collectVarNames(it) }.toSet()
}

fun compileExpression(expr: String, knownNames: Set<String>): CompiledExpression {
    val parser = ExprParser(expr)
    val root = parser.parseExpr()
    if (parser.pos < expr.length) {
        throw IllegalArgumentException(
            "Unexpected character '${expr[parser.pos]}' at position ${parser.pos} in expression: $expr"
        )
    }
    val names = collectVarNames(root)
    val unknown = names - knownNames
    if (unknown.isNotEmpty()) {
        throw IllegalArgumentException("Unknown names in expression '$expr': $unknown")
    }
    val evaluator: (Map<String, Double>) -> Double = { vars ->
        val raw = evalNode(root, vars)
        if (raw.isNaN() || raw.isInfinite()) 0.0 else raw
    }
    return CompiledExpression(evaluator, names)
}

private class ExprParser(private val input: String) {
    var pos = 0

    private fun skipWs() {
        while (pos < input.length && input[pos].isWhitespace()) pos++
    }

    fun parseExpr(): Node {
        var left = parseTerm()
        skipWs()
        while (pos < input.length && (input[pos] == '+' || input[pos] == '-')) {
            val op = input[pos++]
            skipWs()
            val right = parseTerm()
            left = Node.BinOp(op, left, right)
            skipWs()
        }
        return left
    }

    private fun parseTerm(): Node {
        var left = parseFactor()
        skipWs()
        while (pos < input.length && (input[pos] == '*' || input[pos] == '/')) {
            val op = input[pos++]
            skipWs()
            val right = parseFactor()
            left = Node.BinOp(op, left, right)
            skipWs()
        }
        return left
    }

    private fun parseFactor(): Node {
        skipWs()
        if (pos < input.length && input[pos] == '-') {
            pos++
            return Node.Neg(parseFactor())
        }
        return parsePrimary()
    }

    private fun parsePrimary(): Node {
        skipWs()
        if (pos >= input.length) throw IllegalArgumentException("Unexpected end of expression: $input")
        return when {
            input[pos] == '(' -> {
                pos++
                val inner = parseExpr()
                skipWs()
                if (pos >= input.length || input[pos] != ')')
                    throw IllegalArgumentException("Expected ')' in expression: $input")
                pos++
                inner
            }
            input[pos].isDigit() || input[pos] == '.' -> parseNumber()
            input[pos].isLetter() || input[pos] == '_' -> parseIdent()
            else -> throw IllegalArgumentException(
                "Unexpected character '${input[pos]}' at position $pos in expression: $input"
            )
        }
    }

    private fun parseNumber(): Node.Num {
        val start = pos
        while (pos < input.length && (input[pos].isDigit() || input[pos] == '.')) pos++
        val s = input.substring(start, pos)
        return Node.Num(
            s.toDoubleOrNull() ?: throw IllegalArgumentException("Invalid number '$s' in expression: $input")
        )
    }

    private fun parseIdent(): Node {
        val start = pos
        while (pos < input.length && (input[pos].isLetterOrDigit() || input[pos] == '_')) pos++
        val name = input.substring(start, pos)
        skipWs()
        if (pos < input.length && input[pos] == '(') {
            if (name !in KNOWN_FUNCTIONS)
                throw IllegalArgumentException("Unknown function '$name' in expression: $input")
            pos++ // consume '('
            val args = mutableListOf<Node>()
            skipWs()
            if (pos < input.length && input[pos] != ')') {
                args.add(parseExpr())
                skipWs()
                while (pos < input.length && input[pos] == ',') {
                    pos++
                    skipWs()
                    args.add(parseExpr())
                    skipWs()
                }
            }
            if (pos >= input.length || input[pos] != ')')
                throw IllegalArgumentException("Expected ')' after function arguments in expression: $input")
            pos++ // consume ')'
            return Node.FuncCall(name, args)
        }
        return Node.Var(name)
    }
}
