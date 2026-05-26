package ch.obermuhlner.kimage.core.image.remap

fun resolveSignalOrder(dependencies: Map<String, Set<String>>): List<String> {
    val sorted = mutableListOf<String>()
    val visited = mutableSetOf<String>()
    val inStack = mutableSetOf<String>()

    fun dfs(name: String, path: List<String>) {
        if (name in inStack) {
            val cycleStart = path.indexOf(name)
            val cycle = path.subList(cycleStart, path.size) + name
            throw IllegalArgumentException(
                "Cycle detected in signal dependencies: ${cycle.joinToString(" -> ")}"
            )
        }
        if (name in visited) return
        inStack.add(name)
        for (dep in (dependencies[name] ?: emptySet())) {
            dfs(dep, path + name)
        }
        inStack.remove(name)
        visited.add(name)
        sorted.add(name)
    }

    for (name in dependencies.keys) {
        if (name !in visited) {
            dfs(name, emptyList())
        }
    }

    return sorted
}
