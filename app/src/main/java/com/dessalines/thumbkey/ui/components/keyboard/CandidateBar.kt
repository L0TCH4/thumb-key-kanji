package com.dessalines.thumbkey.ui.components.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dessalines.thumbkey.IMEService
import com.dessalines.thumbkey.textprocessors.JapaneseTextProcessor

/** Conversion candidates above the keys. Always the same height, so the app doesn't jump. */
@Composable
fun CandidateBar(
    ime: IMEService,
    width: Dp,
) {
    val candidates = JapaneseTextProcessor.candidates
    val selected = JapaneseTextProcessor.selected
    val state = rememberLazyListState()
    LaunchedEffect(candidates, selected) { state.scrollToItem(selected.coerceAtLeast(0)) }

    LazyRow(
        state = state,
        modifier =
            Modifier
                .width(width)
                .height(44.dp)
                .background(MaterialTheme.colorScheme.surface),
    ) {
        itemsIndexed(candidates) { index, candidate ->
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .fillMaxHeight()
                        .background(
                            if (index == selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                        ).clickable { JapaneseTextProcessor.choose(ime, candidate) }
                        .padding(horizontal = 14.dp),
            ) {
                Text(
                    text = candidate.surface,
                    fontSize = 18.sp,
                    maxLines = 1,
                    color =
                        if (index == selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                )
            }
        }
    }
}
