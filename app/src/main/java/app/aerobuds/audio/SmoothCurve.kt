package app.aerobuds.audio

/**
 * Smooth curve through evenly spaced points (monotone cubic), so it never overshoots a band.
 * Returns [steps] samples per segment plus the end point.
 */
fun smoothCurve(points: List<Float>, steps: Int = 12): List<Float> {
    if (points.size < 2) return points
    val delta = (0 until points.size - 1).map { points[it + 1] - points[it] }
    val slope = points.indices.map { i ->
        val a = delta.getOrNull(i - 1)
        val b = delta.getOrNull(i)
        when {
            a == null -> b!!
            b == null -> a
            a * b <= 0f -> 0f
            else -> 2f * a * b / (a + b)
        }
    }
    val out = ArrayList<Float>((points.size - 1) * steps + 1)
    for (i in delta.indices) {
        for (s in 0 until steps) {
            val t = s / steps.toFloat()
            val t2 = t * t
            val t3 = t2 * t
            out += (2 * t3 - 3 * t2 + 1) * points[i] + (t3 - 2 * t2 + t) * slope[i] +
                (-2 * t3 + 3 * t2) * points[i + 1] + (t3 - t2) * slope[i + 1]
        }
    }
    out += points.last()
    return out
}
