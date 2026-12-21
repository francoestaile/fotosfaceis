package com.francoestaile.fotosfaceis.frames

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameSelectorTest {

    @Test
    fun `best per window keeps only the sharpest frame of each window`() {
        val samples = listOf(
            FrameScore(0, 10f),
            FrameScore(100_000, 90f),
            FrameScore(600_000, 40f),
            FrameScore(800_000, 20f),
            FrameScore(1_400_000, 70f),
            FrameScore(1_500_000, 80f),
        )
        val best = FrameSelector.bestPerWindow(samples, 750_000L)
        // janela 0: 0 e 100_000 -> 100_000 (90); janela 1: 800_000 e 1_400_000 -> 1_400_000 (70);
        // janela 2: 1_500_000 -> 1_500_000 (80)
        assertEquals(listOf(100_000L, 1_400_000L, 1_500_000L), best.map { it.timestampUs })
        assertEquals(listOf(90f, 70f, 80f), best.map { it.sharpness })
    }

    @Test
    fun `tie in sharpness prefers the earlier frame`() {
        val samples = listOf(
            FrameScore(400_000, 50f),
            FrameScore(100_000, 50f),
        )
        val best = FrameSelector.bestPerWindow(samples, 750_000L)
        assertEquals(listOf(100_000L), best.map { it.timestampUs })
    }

    @Test
    fun `non finite sharpness is ignored`() {
        val samples = listOf(
            FrameScore(0, Float.NaN),
            FrameScore(10_000, Float.POSITIVE_INFINITY),
        )
        assertTrue(FrameSelector.bestPerWindow(samples, 750_000L).isEmpty())
    }

    @Test
    fun `irregular VFR timestamps are grouped by real time windows not by index`() {
        // 12 quadros com intervalos irregulares (simulação VFR): 0, 33ms, 120ms, 300ms, 450ms,
        // 900ms, 1_050ms, 1_200ms, 1_700ms, 2_100ms, 2_260ms, 3_400ms.
        val timesMs = listOf(0, 33, 120, 300, 450, 900, 1_050, 1_200, 1_700, 2_100, 2_260, 3_400)
        val samples = timesMs.mapIndexed { i, ms -> FrameScore(ms * 1000L, 10f + i) }
        val best = FrameSelector.bestPerWindow(samples, 750_000L)
        // janela 0 [0,750): 0..450 -> maior i=4 (450ms)
        // janela 1 [750,1500): 900,1050,1200 -> i=7 (1200ms)
        // janela 2 [1500,2250): 1700,2100 -> i=9 (2100ms)
        // janela 3 [2250,3000): 2260 -> i=10 (2260ms)
        // janela 4 [3000,3750): 3400 -> i=11 (3400ms)
        assertEquals(
            listOf(450_000L, 1_200_000L, 2_100_000L, 2_260_000L, 3_400_000L),
            best.map { it.timestampUs },
        )
        // Com minCandidates=5 e exatamente 5 janelas, todas sobrevivem mesmo com pontuações díspares?
        // (aqui as pontuações são próximas; o corte pela mediana mantém todas acima de 50% da mediana)
        val all = FrameSelector.filterCandidates(best, TriageConfig(minCandidates = 5))
        assertEquals(5, all.size)
    }

    @Test
    fun `median handles odd and even sizes`() {
        assertEquals(0f, FrameSelector.median(emptyList()))
        assertEquals(5f, FrameSelector.median(listOf(5f)))
        assertEquals(3f, FrameSelector.median(listOf(9f, 1f, 3f)))
        assertEquals(5f, FrameSelector.median(listOf(10f, 2f, 6f, 4f)))
    }

    @Test
    fun `drops windows below half the median when enough candidates remain`() {
        val best = listOf(
            FrameScore(0, 100f),
            FrameScore(750_000, 95f),
            FrameScore(1_500_000, 90f),
            FrameScore(2_250_000, 85f),
            FrameScore(3_000_000, 10f), // abaixo de 50% da mediana (90)
            FrameScore(3_750_000, 0f),
        )
        val out = FrameSelector.filterCandidates(best, TriageConfig(minCandidates = 5))
        // Mediana = (85 + 90)/2 = 87.5 -> corte 43.75 -> sobram 4 (< minCandidates=5) → relaxa e mantém as 5 melhores.
        assertEquals(listOf(0L, 750_000L, 1_500_000L, 2_250_000L, 3_000_000L), out.map { it.timestampUs })

        // Sem relaxamento (minCandidates=3), o corte vale: 4 quadros acima do corte.
        val strict = FrameSelector.filterCandidates(best, TriageConfig(minCandidates = 3))
        assertEquals(4, strict.size)
    }

    @Test
    fun `few candidates trigger relaxation and keep the sharpest available`() {
        val best = listOf(
            FrameScore(0, 100f),
            FrameScore(750_000, 80f),
            FrameScore(1_500_000, 1f),
            FrameScore(2_250_000, 2f),
        )
        val out = FrameSelector.filterCandidates(best, TriageConfig(minCandidates = 4))
        // Mediana = (2+80)/2 = 41 → corte 20.5; só 2 passariam. Relaxa e mantém todas as 4 disponíveis.
        assertEquals(listOf(0L, 750_000L, 1_500_000L, 2_250_000L), out.map { it.timestampUs })
    }

    @Test
    fun `relaxation when fewer candidates than min but more windows available keeps sharpest min`() {
        val best = listOf(
            FrameScore(0, 100f),
            FrameScore(750_000, 90f),
            FrameScore(1_500_000, 80f),
            FrameScore(2_250_000, 1f),
            FrameScore(3_000_000, 2f),
            FrameScore(3_750_000, 0.5f),
        )
        // Mediana = (2+80)/2 = 41 → corte 20.5; sobram 3 (< 5). Relaxa: 5 mais nítidas.
        val out = FrameSelector.filterCandidates(best, TriageConfig(minCandidates = 5))
        assertEquals(5, out.size)
        assertEquals(listOf(0L, 750_000L, 1_500_000L, 2_250_000L, 3_000_000L), out.map { it.timestampUs })
    }

    @Test
    fun `caps total candidates at max keeping the sharpest in chronological order`() {
        val best = (0 until 200).map { i -> FrameScore(i * 800_000L, (i % 10 + 1).toFloat()) }
        // 200 janelas, pontuações 1..10 repetidas → mediana 5.5, corte 2.75 → 160 passam (>120)
        val out = FrameSelector.filterCandidates(best, TriageConfig(maxCandidates = 120))
        assertEquals(120, out.size)
        assertTrue(out.zipWithNext().all { (a, b) -> a.timestampUs < b.timestampUs })
        assertTrue(out.all { it.sharpness >= 5f })
        // As 120 mais nítidas (empate → mais cedo): as 8 primeiras de cada 10 ficam de fora e sobram as de nota 10..?
        assertEquals(120, out.map { it.timestampUs }.distinct().size)
    }

    @Test
    fun `select combines window bests and filtering`() {
        val samples = (0 until 30).flatMap { w ->
            listOf(
                FrameScore(w * 1_000_000L, 50f),
                FrameScore(w * 1_000_000L + 300_000L, 100f),
                FrameScore(w * 1_000_000L + 600_000L, 40f),
            )
        }
        val out = FrameSelector.select(samples, TriageConfig(windowUs = 1_000_000L))
        assertEquals(30, out.size)
        assertTrue(out.all { it.timestampUs % 1_000_000L == 300_000L })
        assertTrue(out.all { it.sharpness == 100f })
    }

    @Test
    fun `empty input returns empty output and config rejects non positive window`() {
        assertTrue(FrameSelector.select(emptyList()).isEmpty())
        assertTrue(FrameSelector.filterCandidates(emptyList(), TriageConfig()).isEmpty())
        var threw = false
        try {
            TriageConfig(windowUs = 0L)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }
}
