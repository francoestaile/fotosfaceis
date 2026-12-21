package com.francoestaile.fotosfaceis.ui.triage

/** Operações imutáveis usadas pela grade para reagrupar itens. */
object TriageReorderLogic {
    fun discard(ids: List<Long>, target: Long): List<Long> = ids.filterNot { it == target }

    fun undo(ids: List<Long>, originalIds: List<Long>, target: Long): List<Long> {
        if (target in ids) return ids
        val originalIndex = originalIds.indexOf(target)
        if (originalIndex < 0) return ids
        val mutable = ids.toMutableList()
        val nextIndex = originalIndex.coerceAtMost(mutable.size)
        mutable.add(nextIndex, target)
        return mutable
    }

    fun refilter(source: List<Long>, kept: Set<Long>, discarded: Set<Long>, filter: Int): List<Long> =
        source.filter { id ->
            when (filter) {
                1 -> id in kept
                2 -> id in discarded
                else -> true
            }
        }.distinct()

    fun rapidDiscard(ids: List<Long>, targets: List<Long>): List<Long> {
        val remove = targets.toSet()
        return ids.filterNot { it in remove }.distinct()
    }
}
