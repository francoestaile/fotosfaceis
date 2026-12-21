package com.francoestaile.fotosfaceis.camera

import com.francoestaile.fotosfaceis.filter.FilterRecipe
import com.francoestaile.fotosfaceis.filter.Presets
import com.francoestaile.fotosfaceis.filter.RecipeToUniforms
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Receita de filtro "ao vivo" atual (compartilhada entre a tela da câmera, o painel 🎨
 * e o Diagnóstico). Sempre saneada por [RecipeToUniforms.sanitize].
 */
class CameraUiState {
    private val _recipe = MutableStateFlow(Presets.recipeFor("natural"))
    val recipe: StateFlow<FilterRecipe> = _recipe.asStateFlow()

    fun update(transform: (FilterRecipe) -> FilterRecipe) {
        _recipe.update { current -> RecipeToUniforms.sanitize(transform(current)) }
    }

    fun set(recipe: FilterRecipe) {
        _recipe.value = RecipeToUniforms.sanitize(recipe)
    }
}
