package com.glissanki.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart

/**
 * Bare Vico line chart with no axes — a compact sparkline for showing a short
 * numeric series' trend at a glance.
 *
 * Extracted from `StatsScreen`'s `MasterySparklineChart` so it can be reused by any
 * screen that needs the same shape (e.g. Song Detail's tempo-over-time chart).
 */
@Composable
internal fun SparklineChart(
    points: List<Int>,
    modifier: Modifier = Modifier,
) {
    val modelProducer = remember { CartesianChartModelProducer() }

    LaunchedEffect(points) {
        modelProducer.runTransaction {
            lineModel { series(y = points) }
        }
    }

    CartesianChartHost(
        chart = rememberCartesianChart(
            rememberLineCartesianLayer(),
        ),
        modelProducer = modelProducer,
        modifier = modifier,
    )
}
