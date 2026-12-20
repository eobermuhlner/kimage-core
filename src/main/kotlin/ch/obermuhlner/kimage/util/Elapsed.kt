package ch.obermuhlner.kimage.util

fun <T> elapsed(name: String, func: () -> T): T {
    Log.info("Started  $name ...")
    val startMillis = System.currentTimeMillis()
    val result = func()
    val endMillis = System.currentTimeMillis()
    Log.info("Finished $name in ${endMillis - startMillis} ms")

    return result
}