// Check when a storage estimate changes from days to months or years.
package com.cvke.fridge.ui

import com.cvke.fridge.R
import org.junit.Assert.assertEquals
import org.junit.Test

class ExpiryDurationTest {
    @Test
    fun onlyLongEstimatesUseApproximateMonthsAndYears() {
        fun check(days: Int, label: Int, amount: Int) {
            val exact = ExpiryDuration(R.plurals.expires_in_days, days)
            assertEquals(exact, expiryDuration(days, estimated = false))
            assertEquals(ExpiryDuration(label, amount), expiryDuration(days, estimated = true))
        }

        check(59, R.plurals.expires_in_days, 59)
        check(60, R.plurals.expiry_about_months, 2)
        check(80, R.plurals.expiry_about_months, 3)
        check(180, R.plurals.expiry_about_months, 6)
        check(365, R.plurals.expiry_about_months, 12)
        check(540, R.plurals.expiry_about_months, 18)
        check(730, R.plurals.expiry_about_years, 2)
        check(1095, R.plurals.expiry_about_years, 3)
        check(1825, R.plurals.expiry_about_years, 5)
        check(2920, R.plurals.expiry_about_years, 8)
    }
}
