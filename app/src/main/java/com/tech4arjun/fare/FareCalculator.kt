package com.tech4arjun.fare

import java.time.LocalTime
import kotlin.math.min
import kotlin.math.roundToInt

/** Rules taken from the Rate Card (Bike). Change numbers here if the card changes. */
object FareRules {
    const val SLAB1_END = 2.0;  const val SLAB1_RATE = 10.0   // 0-2 km
    const val SLAB2_END = 4.0;  const val SLAB2_RATE = 8.0    // 2-4 km
    const val SLAB3_END = 100.0; const val SLAB3_RATE = 9.0   // 4-100 km
    const val BASE_FARE = 1.0
    const val FREE_WAIT_MIN = 5
    const val WAIT_RATE = 1.0
    const val WAIT_MAX = 15.0
    const val NIGHT_PERCENT = 0.25
    const val MAX_CANCEL_FARE = 32.0
}

data class FareBreakdown(
    val distanceFare: Double,
    val baseFare: Double,
    val waitFare: Double,
    val nightExtra: Double,
    val surge: Double,
    val total: Double
)

object FareCalculator {

    fun isNight(time: LocalTime = LocalTime.now()): Boolean =
        time.hour >= 22 || time.hour < 6   // 10:00pm - 6:00am

    fun distanceFare(km: Double): Double {
        val d = min(km, FareRules.SLAB3_END).coerceAtLeast(0.0)
        val s1 = min(d, FareRules.SLAB1_END) * FareRules.SLAB1_RATE
        val s2 = (min(d, FareRules.SLAB2_END) - FareRules.SLAB1_END).coerceAtLeast(0.0) * FareRules.SLAB2_RATE
        val s3 = (d - FareRules.SLAB2_END).coerceAtLeast(0.0) * FareRules.SLAB3_RATE
        return s1 + s2 + s3
    }

    fun waitFare(waitMinutes: Int): Double =
        min((waitMinutes - FareRules.FREE_WAIT_MIN).coerceAtLeast(0) * FareRules.WAIT_RATE, FareRules.WAIT_MAX)

    fun calculate(
        km: Double,
        waitMinutes: Int = 0,
        night: Boolean = isNight(),
        surge: Double = 0.0
    ): FareBreakdown {
        val dist = distanceFare(km)
        val base = FareRules.BASE_FARE
        val wait = waitFare(waitMinutes)
        // Night fare = +25% on Base, Time (wait) and Distance fare
        val nightExtra = if (night) (dist + base + wait) * FareRules.NIGHT_PERCENT else 0.0
        val total = dist + base + wait + nightExtra + surge
        return FareBreakdown(dist, base, wait, nightExtra, surge, total)
    }
}

fun Double.rupee(): String = "₹" + (this * 100).roundToInt().div(100.0)
