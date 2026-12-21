package com.francoestaile.fotosfaceis.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ExposureControl(
    modifier: Modifier = Modifier,
    value: Int,
    min: Int,
    max: Int,
    stepNumerator: Int,
    stepDenominator: Int,
    onChange: (Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0x77000000))
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        RepeatButton(text = "➕", enabled = value < max, onRepeat = { onChange(value + 1) })
        Box(modifier = Modifier.width(46.dp).height(190.dp), contentAlignment = Alignment.Center) {
            Slider(
                value = value.toFloat(),
                onValueChange = { raw -> onChange(ExposureLogic.snapIndex(raw, min, max)) },
                valueRange = min.toFloat()..max.toFloat(),
                steps = (max - min - 1).coerceAtLeast(0),
                modifier = Modifier.width(180.dp).rotate(-90f),
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color(0xFFFFC107),
                    inactiveTrackColor = Color(0x66FFFFFF),
                ),
            )
        }
        RepeatButton(text = "➖", enabled = value > min, onRepeat = { onChange(value - 1) })
        Text(
            text = ExposureLogic.evText(value, stepNumerator, stepDenominator),
            color = Color.White,
            fontSize = 11.sp,
        )
        TextButton(onClick = { onChange(0) }, modifier = Modifier.size(width = 40.dp, height = 40.dp)) {
            Text("0", color = Color.White, fontSize = 12.sp)
        }
    }
}

@Composable
private fun RepeatButton(
    text: String,
    enabled: Boolean,
    onRepeat: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var repeatJob: Job? = null
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (enabled) Color(0x99000000) else Color(0x44000000))
            .combinedClickable(
                enabled = enabled,
                onClick = onRepeat,
                onLongClick = {
                    repeatJob?.cancel()
                    repeatJob = scope.launch {
                        delay(350)
                        while (enabled) {
                            onRepeat()
                            delay(140)
                        }
                    }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (enabled) Color.White else Color(0x88FFFFFF), fontSize = 18.sp)
    }
}
