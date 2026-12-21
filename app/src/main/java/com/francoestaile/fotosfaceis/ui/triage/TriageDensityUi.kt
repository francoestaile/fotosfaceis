package com.francoestaile.fotosfaceis.ui.triage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.francoestaile.fotosfaceis.R
import com.francoestaile.fotosfaceis.frames.TriageDensity

@Composable
fun TriageDensitySelector(selected: TriageDensity, onSelected: (TriageDensity) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TriageDensity.entries.forEach { density ->
            val label = when (density) {
                TriageDensity.FEW -> stringResource(R.string.triage_density_few)
                TriageDensity.NORMAL -> stringResource(R.string.triage_density_normal)
                TriageDensity.MANY -> stringResource(R.string.triage_density_many)
            }
            FilterChip(
                selected = selected == density,
                onClick = { onSelected(density) },
                label = { Text(label) },
            )
        }
    }
}
