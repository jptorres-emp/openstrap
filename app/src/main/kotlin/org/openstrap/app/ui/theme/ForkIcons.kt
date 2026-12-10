package org.openstrap.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * The fork's icons that the original no longer has, drawn as [AppIcons] draws its own: Hugeicons' free stroke rounded
 * set (MIT licensed, see licenses/MIT-Hugeicons.txt), stroked 1.5 with round caps and joins on its 24 grid.
 */
object ForkIcons {
    /** A line rising over an axis, for the weight log's row on You. */
    val ChartLine: ImageVector by lazy {
        stroked(
            "ChartLine",
            "M21 21H10C6.70017 21 5.05025 21 4.02513 19.9749C3 18.9497 3 17.2998 3 14V3",
            "M5 20C5.43938 16.8438 7.67642 8.7643 10.4282 8.7643C12.3301 8.7643 12.8226 12.6353 14.6864 12.6353" +
                "C17.8931 12.6353 17.4282 4 21 4",
        )
    }
}

/** Hugeicons' grid and stroke. */
private const val GRID = 24f
private const val STROKE = 1.5f

private fun stroked(name: String, vararg paths: String): ImageVector =
    ImageVector.Builder("Hugeicons.$name", GRID.dp, GRID.dp, viewportWidth = GRID, viewportHeight = GRID).apply {
        for (d in paths) addPath(
            PathParser().parsePathString(d).toNodes(),
            stroke = SolidColor(Color.Black), strokeLineWidth = STROKE,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
    }.build()
