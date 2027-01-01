package com.tech4arjun.fare

import java.time.LocalTime
import kotlin.math.min
import kotlin.math.roundToInt

/** Rules taken from the Rate Card (Bike). Waiting charges removed. */
object FareRules {
    const val SLAB1_END = 2.0;   const val SLAB1_RATE = 10.0  // 0-2 km
    const val SLAB2_END = 4.0;   const val SLAB2_RATE = 8.0   // 2-4 km
    const val SLAB3_END = 100.0; const val SLAB3_RATE = 9.0   // 4-100 km
    const val BASE_FARE = 1.0
    const val NIGHT_PERCENT = 0.25
}

data class FareBreakdown(
    val distanceFare: Double,
    val baseFare: Double,
    val nightExtra: Double,
    val surge: Double,
    val total: Double
)

object FareCalculator {

    fun isNight(time: LocalTime = LocalTime.now()): Boolean =
        time.hour >= 22 || time.hour < 6 // 10:00pm - 6:00am

    fun distanceFare(km: Double): Double {
        val d = min(km, FareRules.SLAB3_END).coerceAtLeast(0.0)
        val s1 = min(d, FareRules.SLAB1_END) * FareRules.SLAB1_RATE
        val s2 = (min(d, FareRules.SLAB2_END) - FareRules.SLAB1_END).coerceAtLeast(0.0) * FareRules.SLAB2_RATE
        val s3 = (d - FareRules.SLAB2_END).coerceAtLeast(0.0) * FareRules.SLAB3_RATE
        return s1 + s2 + s3
    }

    fun calculate(
        km: Double,
        night: Boolean = isNight(),
        surge: Double = 0.0
    ): FareBreakdown {
        val dist = distanceFare(km)
        val base = FareRules.BASE_FARE
        // Night fare = +25% on Base + Distance fare
        val nightExtra = if (night) (dist + base) * FareRules.NIGHT_PERCENT else 0.0
        val total = dist + base + nightExtra + surge
        return FareBreakdown(dist, base, nightExtra, surge, total)
    }
}

fun Double.rupee(): String = "₹" + ((this * 100).roundToInt() / 100.0).let {
    if (it % 1.0 == 0.0) it.toInt().toString() else "%.2f".format(it)
}
