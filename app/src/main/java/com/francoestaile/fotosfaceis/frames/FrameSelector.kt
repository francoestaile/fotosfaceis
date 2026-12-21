package com.francoestaile.fotosfaceis.frames

/** Quadro com instante real (presentationTimeUs) e pontuação de nitidez. */
data class FrameScore(val timestampUs: Long, val sharpness: Float)

/** Parâmetros da seleção de candidatas (janela ~0,75 s; corte pela mediana; máximo ~120). */
data class TriageConfig(
    val windowUs: Long = 750_000L,
    val dropBelowMedianFraction: Float = 0.5f,
    val minCandidates: Int = 5,
    val maxCandidates: Int = 120,
) {
    init {
        require(windowUs > 0L) { "windowUs precisa ser > 0" }
    }
}

/**
 * Seleção pura de quadros candidatos (testável em JVM, sem Android):
 * - agrupa por janela de tempo [TriageConfig.windowUs] usando o timestamp REAL do quadro (VFR ok);
 * - guarda o quadro mais nítido de cada janela;
 * - descarta janelas abaixo de ~50% da mediana das melhores pontuações;
 * - se sobrarem menos de [TriageConfig.minCandidates], relaxa o corte (mantém as melhores);
 * - limita a [TriageConfig.maxCandidates], mantendo as mais nítidas;
 * - devolve em ordem cronológica.
 */
object FrameSelector {

    fun windowIndexOf(timestampUs: Long, windowUs: Long): Long {
        val ts = timestampUs.coerceAtLeast(0L)
        return ts / windowUs
    }

    /** Melhor quadro (maior nitidez; empate → mais cedo) por janela, em ordem cronológica. */
    fun bestPerWindow(samples: List<FrameScore>, windowUs: Long): List<FrameScore> {
        val best = LinkedHashMap<Long, FrameScore>()
        for (s in samples) {
            if (!s.sharpness.isFinite()) continue
            val w = windowIndexOf(s.timestampUs, windowUs)
            val cur = best[w]
            if (cur == null || s.sharpness > cur.sharpness ||
                (s.sharpness == cur.sharpness && s.timestampUs < cur.timestampUs)
            ) {
                best[w] = s
            }
        }
        return best.entries.sortedBy { it.key }.map { it.value }
    }

    /** Mediana de uma lista de pontuações (0 se vazia). */
    fun median(values: List<Float>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2f
    }

    /** Aplica o corte pela mediana, relaxa se faltar quantidade e limita o total. */
    fun filterCandidates(windowBests: List<FrameScore>, config: TriageConfig = TriageConfig()): List<FrameScore> {
        if (windowBests.isEmpty()) return emptyList()
        val med = median(windowBests.map { it.sharpness })
        val threshold = med * config.dropBelowMedianFraction
        var kept = windowBests.filter { it.sharpness >= threshold }
        if (kept.size < config.minCandidates) {
            // Relaxa: mantém as melhores disponíveis (pelo menos as minCandidates mais nítidas).
            kept = windowBests.sortedWith(
                compareByDescending<FrameScore> { it.sharpness }.thenBy { it.timestampUs },
            ).take(config.minCandidates)
        }
        if (kept.size > config.maxCandidates) {
            kept = kept.sortedWith(
                compareByDescending<FrameScore> { it.sharpness }.thenBy { it.timestampUs },
            ).take(config.maxCandidates)
        }
        return kept.sortedBy { it.timestampUs }
    }

    /**
     * Seleção completa a partir de todas as amostras (quadros analisados).
     * É a mesma coisa que [bestPerWindow] seguido de [filterCandidates].
     */
    fun select(samples: List<FrameScore>, config: TriageConfig = TriageConfig()): List<FrameScore> =
        filterCandidates(bestPerWindow(samples, config.windowUs), config)
}
