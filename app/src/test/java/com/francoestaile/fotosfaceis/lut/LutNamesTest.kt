package com.francoestaile.fotosfaceis.lut

import org.junit.Assert.assertEquals
import org.junit.Test

class LutNamesTest {

    @Test
    fun `normalizes real file names as specified`() {
        assertEquals("presetpro_gold_200.cube", LutNames.normalizeFileName("Presetpro  - Gold 200.cube"))
        assertEquals("presetpro_film_style.cube", LutNames.normalizeFileName("Presetpro - Film Style.cube"))
        assertEquals("presetpro_color_film.cube", LutNames.normalizeFileName("Presetpro Color Film.cube"))
        assertEquals("presetpro_fuji_portrait.cube", LutNames.normalizeFileName("Presetpro - Fuji Portrait.cube"))
        assertEquals("presetpro_filmmaker.cube", LutNames.normalizeFileName("Presetpro - Filmmaker.cube"))
        assertEquals("presetpro_nomad.cube", LutNames.normalizeFileName("Presetpro - Nomad.cube"))
    }

    @Test
    fun `strips accents strips paths and cleans invalid characters`() {
        assertEquals("cafe_acao.cube", LutNames.normalizeFileName("Café Ação.CUBE"))
        assertEquals("meu_filtro.cube", LutNames.normalizeFileName("C:\\LUTs\\Meu   Filtro!!.cube"))
        assertEquals("a_b_c.cube", LutNames.normalizeFileName("__a__b--c__"))
        assertEquals("lut.cube", LutNames.normalizeFileName("___...---"))
        assertEquals("lut.cube", LutNames.normalizeFileName(""))
        assertEquals("foo_bar_2.cube", LutNames.normalizeFileName("foo_bar_2"))
        assertEquals("ja_tem_extensao.cube.cube", LutNames.normalizeFileName("já tem extensão.cube.cube"))
    }

    @Test
    fun `collision appends suffix before extension`() {
        assertEquals("filtro.cube", LutNames.uniqueFileName("filtro.cube", emptySet()))
        assertEquals("filtro_2.cube", LutNames.uniqueFileName("filtro.cube", setOf("filtro.cube")))
        assertEquals(
            "filtro_3.cube",
            LutNames.uniqueFileName("filtro.cube", setOf("filtro.cube", "filtro_2.cube")),
        )
    }

    @Test
    fun `derives friendly names from normalized file names`() {
        assertEquals("Gold 200", LutNames.deriveDisplayName("presetpro_gold_200.cube"))
        assertEquals("Film Style", LutNames.deriveDisplayName("presetpro_film_style.cube"))
        assertEquals("Color Film", LutNames.deriveDisplayName("presetpro_color_film.cube"))
        assertEquals("Fuji Portrait", LutNames.deriveDisplayName("presetpro_fuji_portrait.cube"))
        assertEquals("Filmmaker", LutNames.deriveDisplayName("presetpro_filmmaker.cube"))
        assertEquals("Nomad", LutNames.deriveDisplayName("presetpro_nomad.cube"))
        assertEquals("Meu Filtro", LutNames.deriveDisplayName("meu_filtro.cube"))
        assertEquals("LUT", LutNames.deriveDisplayName(".cube"))
    }
}
