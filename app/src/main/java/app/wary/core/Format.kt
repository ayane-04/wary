package app.wary.core

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10

object Format {
    private const val DASH = "—"
    private const val MINUS = "−"
    private val SUBSCRIPT = charArrayOf('₀', '₁', '₂', '₃', '₄', '₅', '₆', '₇', '₈', '₉')

    fun usdCompact(value: Double?): String {
        if (value == null || value.isNaN()) return DASH
        val sign = if (value < 0) MINUS else ""
        val v = abs(value)
        val body = when {
            v >= 1e12 -> String.format(Locale.US, "%.2fT", v / 1e12)
            v >= 1e9 -> String.format(Locale.US, "%.2fB", v / 1e9)
            v >= 1e6 -> String.format(Locale.US, "%.2fM", v / 1e6)
            v >= 1e4 -> String.format(Locale.US, "%.1fK", v / 1e3)
            v >= 1e3 -> String.format(Locale.US, "%.2fK", v / 1e3)
            v >= 100 -> String.format(Locale.US, "%.0f", v)
            v >= 1 -> String.format(Locale.US, "%.2f", v)
            v == 0.0 -> "0"
            else -> String.format(Locale.US, "%.2f", v)
        }
        return "$sign$$body"
    }

    fun usdPrice(value: Double?): String {
        if (value == null || value.isNaN()) return DASH
        if (value == 0.0) return "$0"
        val v = abs(value)
        val sign = if (value < 0) MINUS else ""
        val body = when {
            v >= 1000 -> String.format(Locale.US, "%,.2f", v)
            v >= 1 -> String.format(Locale.US, "%.2f", v)
            v >= 0.01 -> String.format(Locale.US, "%.4f", v)
            v >= 0.001 -> String.format(Locale.US, "%.5f", v)
            else -> subscriptZeros(v)
        }
        return "$sign$$body"
    }

    private fun subscriptZeros(v: Double): String {
        val zeros = (-floor(log10(v)) - 1).toInt().coerceAtLeast(0)
        val digits = BigDecimal(v).movePointRight(zeros + 4).setScale(0, RoundingMode.HALF_UP).toPlainString()
            .take(4).trimEnd('0').ifEmpty { "0" }
        val sub = zeros.toString().map { SUBSCRIPT[it - '0'] }.joinToString("")
        return "0.0$sub$digits"
    }

    fun percentSigned(value: Double?, decimals: Int = 1): String {
        if (value == null || value.isNaN()) return DASH
        val sign = when {
            value > 0 -> "+"
            value < 0 -> MINUS
            else -> ""
        }
        return sign + String.format(Locale.US, "%.${decimals}f", abs(value)) + "%"
    }

    fun percent(value: Double?, decimals: Int = 1): String {
        if (value == null || value.isNaN()) return DASH
        return String.format(Locale.US, "%.${decimals}f", value) + "%"
    }

    fun count(value: Long?): String = if (value == null) DASH else String.format(Locale.US, "%,d", value)

    fun amount(value: Double?): String {
        if (value == null || value.isNaN()) return DASH
        val v = abs(value)
        val sign = if (value < 0) MINUS else ""
        val body = when {
            v >= 1e9 -> String.format(Locale.US, "%.2fB", v / 1e9)
            v >= 1e6 -> String.format(Locale.US, "%.2fM", v / 1e6)
            v >= 1e4 -> String.format(Locale.US, "%.1fK", v / 1e3)
            v >= 1 -> BigDecimal(v).setScale(4, RoundingMode.DOWN).stripTrailingZeros().toPlainString()
            v == 0.0 -> "0"
            else -> BigDecimal(v).round(MathContext(4)).stripTrailingZeros().toPlainString()
        }
        return sign + body
    }

    fun ago(then: Instant?, now: Instant = Instant.now()): String {
        if (then == null) return DASH
        val seconds = Duration.between(then, now).seconds
        return when {
            seconds < 45 -> "just now"
            seconds < 3600 -> "${(seconds / 60).coerceAtLeast(1)} min ago"
            seconds < 86_400 -> "${seconds / 3600} h ago"
            seconds < 86_400 * 60 -> "${seconds / 86_400} d ago"
            seconds < 86_400 * 730 -> "${seconds / (86_400 * 30)} mo ago"
            else -> "${seconds / (86_400 * 365)} y ago"
        }
    }

    fun age(duration: Duration?): String {
        if (duration == null || duration.isNegative) return DASH
        val minutes = duration.toMinutes()
        fun plural(n: Long, unit: String) = "$n $unit" + if (n == 1L) "" else "s"
        return when {
            minutes < 60 -> plural(minutes.coerceAtLeast(1), "minute")
            minutes < 60 * 48 -> plural(minutes / 60, "hour")
            minutes < 60 * 24 * 60 -> plural(minutes / (60 * 24), "day")
            minutes < 60 * 24 * 730 -> plural(minutes / (60 * 24 * 30), "month")
            else -> plural(minutes / (60 * 24 * 365), "year")
        }
    }
}
