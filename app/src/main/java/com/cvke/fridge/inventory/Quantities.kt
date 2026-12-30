package com.cvke.fridge.inventory

/**
 * Sums of quantities in thousandths. The forms limit a quantity to 99999.999, but damaged or unusual stored data can
 * have larger values. A sum thus stops at [Long.MAX_VALUE] (and at [Long.MIN_VALUE]) and does not wrap to a value with
 * the wrong sign.
 */
object Quantities {
    /** [a] plus [b], or the nearest limit of [Long] when the sum is outside it. */
    fun plus(a: Long, b: Long): Long {
        val sum = a + b
        // The sum overflows only when a and b have the same sign and the sum has the other sign.
        return if ((a xor sum) and (b xor sum) < 0) (if (a < 0) Long.MIN_VALUE else Long.MAX_VALUE) else sum
    }

    /** The sum of the [values], as [plus] gives it. */
    fun total(values: Iterable<Long>): Long = values.fold(0L, ::plus)

    /** The sum of the quantities that [quantity] gives for the [items], as [plus] gives it. */
    inline fun <T> total(items: Iterable<T>, quantity: (T) -> Long): Long {
        var sum = 0L
        for (item in items) sum = plus(sum, quantity(item))
        return sum
    }
}
