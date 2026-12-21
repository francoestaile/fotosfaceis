package com.francoestaile.fotosfaceis.frames

/** Densidade da triagem e limites definidos pela Correção 6. */
enum class TriageDensity(val windowUs: Long, val candidateLimit: Int) {
    FEW(1_000_000L, 120),
    NORMAL(500_000L, 180),
    MANY(250_000L, 300);

    companion object {
        fun parse(name: String?): TriageDensity = entries.firstOrNull { it.name == name } ?: NORMAL
    }
}

object TriageLogic {
    fun windowFor(density: TriageDensity): Long = density.windowUs

    /** Seleciona timestamps em irregulares preservando um vencedor por janela. */
    fun timestampsByDensity(timestampsUs: List<Long>, density: TriageDensity): List<Long> {
        if (timestampsUs.isEmpty()) return emptyList()
        val sorted = timestampsUs.distinct().sorted()
        val result = mutableListOf<Long>()
        var windowStart = sorted.first()
        var current = sorted.first()
        for (t in sorted) {
            if (t - windowStart >= density.windowUs) {
                result += current
                windowStart = t
            }
            current = t
        }
        result += current
        return result.take(density.candidateLimit).let { if (it.size < 9) it + sorted.take(9 - it.size) else it }.distinct().take(density.candidateLimit)
    }

    fun minimumCandidateCount(candidates: List<Long>): List<Long> {
        if (candidates.size >= 9) return candidates
        val result = candidates.toMutableList()
        var i = 0
        while (result.size < 9 && i < 9) {
            val probe = i * 100_000L
            if (probe !in result) result += probe
            i++
        }
        return result.sorted().take(9)
    }

    fun reusedCandidateCount(previous: Int, density: TriageDensity): Int =
        previous.coerceAtMost(density.candidateLimit)
}
