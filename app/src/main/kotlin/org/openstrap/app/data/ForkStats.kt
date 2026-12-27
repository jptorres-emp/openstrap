package org.openstrap.app.data

import java.time.LocalDate
import kotlin.math.sqrt

/**
 * The statistics behind the fork's progress ([ForkProgress]): the trimmed mean of a window, and the threshold a change
 * between two windows must pass to be more than noise.
 */
object ForkStats {
    /**
     * What a change must pass: max([floor], half the within-person spread s, 1.5 × the standard error of the difference
     * of the means), the error counting each window's nights as fewer as they follow each other alike (lag-1
     * correlation of the residuals, between 0 and [ForkProgress.MAX_LAG_CORRELATION]). [before] and [recent] are
     * (date, value).
     */
    fun threshold(before: List<Pair<LocalDate, Float>>, recent: List<Pair<LocalDate, Float>>, floor: Float): Float {
        val resB = residuals(before)
        val resR = residuals(recent)
        val all = resB + resR
        val dof = all.size - 2
        if (dof < 1) return floor
        val s = sqrt(all.sumOf { (it.second * it.second).toDouble() } / dof).toFloat()
        val rho = lagCorrelation(resB, resR)
        fun effective(n: Int) = (n * (1 - rho) / (1 + rho)).coerceAtLeast(1f)
        val se = s * sqrt(1 / effective(before.size) + 1 / effective(recent.size))
        return maxOf(floor, ForkProgress.SWC_SHARE * s, ForkProgress.SE_TIMES * se)
    }

    /** The mean of [values] without the top and bottom [ForkProgress.TRIM] of them. */
    fun trimmedMean(values: List<Float>): Float {
        val sorted = values.sorted()
        val k = (sorted.size * ForkProgress.TRIM).toInt()
        return sorted.subList(k, sorted.size - k).average().toFloat()
    }

    private fun residuals(values: List<Pair<LocalDate, Float>>): List<Pair<LocalDate, Float>> {
        val mean = values.map { it.second }.average().toFloat()
        return values.sortedBy { it.first }.map { it.first to it.second - mean }
    }

    /** The lag-1 correlation of the residuals over nights that follow each other, in each window. */
    private fun lagCorrelation(vararg windows: List<Pair<LocalDate, Float>>): Float {
        var products = 0.0
        var squares = 0.0
        for (w in windows) {
            w.forEach { squares += it.second * it.second }
            w.zipWithNext().filter { (a, b) -> b.first == a.first.plusDays(1) }
                .forEach { (a, b) -> products += a.second * b.second }
        }
        return if (squares == 0.0) 0f else (products / squares).toFloat().coerceIn(0f, ForkProgress.MAX_LAG_CORRELATION)
    }
}
