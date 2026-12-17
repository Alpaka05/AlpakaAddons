package net.alpaka.addons.features.dps

/**
 * The damage a splash's number stands for. [net.alpaka.addons.features.damagetags.DamageTagFeature]
 * reads the number off the armor stand ("1,971,031", or Hypixel's own short form "139k"); this
 * turns it into an amount.
 */
object SplashDamage {

    /**
     * The amount a splash number stands for, or null for text that is no number: grouped digits
     * ("1,234,567") or a value with a k, M or B ("139.9k", "1.5M"). Hypixel only writes the short
     * form once a number is too long, and then rounds it, so an amount read from one is as exact as
     * the splash itself.
     */
    @JvmStatic
    fun amount(number: String): Long? {
        if (number.isEmpty()) return null
        val factor = when (number.last()) {
            'k', 'K' -> 1_000L
            'm', 'M' -> 1_000_000L
            'b', 'B' -> 1_000_000_000L
            else -> 1L
        }
        val digits = if (factor == 1L) number.replace(",", "") else number.substring(0, number.length - 1)
        if (digits.isEmpty()) return null
        if (factor == 1L) {
            if (!digits.all { it in '0'..'9' }) return null
            return digits.toLongOrNull()
        }
        // A decimal point at most, and digits on both sides of it.
        if (digits.count { it == '.' } > 1 || digits.startsWith('.') || digits.endsWith('.')) return null
        if (!digits.all { it in '0'..'9' || it == '.' }) return null
        val value = digits.toBigDecimalOrNull() ?: return null
        return value.multiply(factor.toBigDecimal()).setScale(0, java.math.RoundingMode.HALF_UP).toLong()
    }
}
