package cz.cng.stanice.data

enum class MeterKind(val unit: String, val decimals: IntRange, val maxStep: Double) {
    HOURS("h", 0..2, 30.0),
    GAS("m³", 0..3, 400.0),
}

object OcrParser {
    private val fixes = mapOf(
        'O' to '0', 'o' to '0', 'D' to '0', 'Q' to '0', 'I' to '1', 'l' to '1', '|' to '1', 'i' to '1',
        'Z' to '2', 'z' to '2', 'S' to '5', 's' to '5', 'G' to '6', 'b' to '6', 'B' to '8', 'g' to '9',
    )
    private val number = Regex("""\d[\d ]*(?:[.,:] ?\d[\d ]*)?""")

    /**
     * Finds likely readings in recognised [lines], best first. Meters often show no decimal point
     * (red digits on a gas meter), so when the [last] reading is known other point positions are tried too.
     */
    fun candidates(lines: List<String>, kind: MeterKind, last: Double?): List<Double> {
        val scores = LinkedHashMap<Double, Double>()
        for (line in lines) {
            val digits = line.count { it.isDigit() }
            val letters = line.count { it.isLetter() && it !in fixes }
            if (digits == 0 || letters > digits) continue
            val text = line.map { fixes[it] ?: it }.joinToString("")
            for (m in number.findAll(text)) {
                val raw = m.value.replace(" ", "").replace(',', '.').replace(':', '.')
                if (raw.count { it.isDigit() } !in 2..9) continue
                for ((value, base) in variants(raw, kind)) {
                    val score = base + plausibility(value, kind, last) + raw.count { it.isDigit() } * 0.1
                    scores[value] = maxOf(scores[value] ?: -100.0, score)
                }
            }
        }
        return scores.entries.sortedByDescending { it.value }.map { it.key }.take(4)
    }

    private fun variants(raw: String, kind: MeterKind): List<Pair<Double, Double>> {
        if ('.' in raw) return listOfNotNull(raw.toDoubleOrNull()?.let { it to 1.0 })
        val usual = if (kind == MeterKind.GAS && raw.length >= 8) 3 else 0
        return kind.decimals.filter { it < raw.length }.mapNotNull { d ->
            val text = if (d == 0) raw else raw.dropLast(d) + "." + raw.takeLast(d)
            text.toDoubleOrNull()?.let { it to if (d == usual) 0.8 else 0.0 }
        }
    }

    private fun plausibility(value: Double, kind: MeterKind, last: Double?): Double = when {
        last == null -> 0.0
        value < last -> -2.0
        value - last <= kind.maxStep -> 5.0
        value - last <= kind.maxStep * 20 -> 1.0
        else -> -1.0
    }
}

/** Turns shaky readings of single video frames into one trustworthy number. */
class LiveConsensus(private val window: Int = 10, private val needed: Int = 4) {
    private val recent = ArrayDeque<Double?>()

    /** Adds the best reading of a frame and returns the number once it repeats often enough. */
    fun add(value: Double?): Double? {
        recent.addLast(value)
        if (recent.size > window) recent.removeFirst()
        val counts = recent.filterNotNull().groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
        val best = counts.firstOrNull() ?: return null
        val second = counts.getOrNull(1)?.value ?: 0
        return best.key.takeIf { best.value >= needed && best.value >= second * 2 }
    }
}
