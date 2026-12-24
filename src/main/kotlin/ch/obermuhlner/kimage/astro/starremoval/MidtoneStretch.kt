package ch.obermuhlner.kimage.astro.starremoval

/**
 * The midtone transfer function, a stretch that can be inverted exactly.
 *
 * It keeps 0 and 1 and maps the `midtones` value to 0.5. Applying it with `1 - midtones` undoes it.
 */
object MidtoneStretch {

    fun mtf(x: Double, midtones: Double): Double =
        if (x <= 0.0) 0.0 else if (x >= 1.0) 1.0 else (midtones - 1.0) * x / ((2.0 * midtones - 1.0) * x - midtones)

    /** The midtones value for which [mtf] maps [x] to [target]. */
    fun midtonesFor(x: Double, target: Double): Double {
        val safeX = x.coerceIn(1e-6, 1.0 - 1e-6)
        return safeX * (1.0 - target) / (safeX * (1.0 - 2.0 * target) + target)
    }
}
