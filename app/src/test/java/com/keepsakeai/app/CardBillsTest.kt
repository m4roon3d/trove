package com.keepsakeai.app

import com.keepsakeai.app.finance.CardBills
import com.keepsakeai.app.finance.CardBills.Row
import org.junit.Assert.assertEquals
import org.junit.Test

class CardBillsTest {
    private val h = 3_600_000L
    private val oct19 = 1_760_860_800_000L

    @Test fun theRepeated19OctPaymentGoes() {
        val rows = listOf(
            Row(1, 67999.38, "Credit card bill XX3092", oct19),
            Row(2, 45701.06, "Credit card bill XX3092", oct19 + 31 * 24 * h),
            Row(3, 67999.38, "Credit card bill XX3092", oct19 + 2 * 60_000),
        )
        assertEquals(setOf(3L), CardBills.repeats(rows))
    }

    @Test fun differentCardsAmountsOrMonthsStay() {
        val rows = listOf(
            Row(1, 5000.0, "Credit card bill XX3092", oct19),
            Row(2, 5000.0, "Credit card bill XX1111", oct19),
            Row(3, 5000.50, "Credit card bill XX3092", oct19),
            Row(4, 5000.0, "Credit card bill XX3092", oct19 + 30 * 24 * h),
        )
        assertEquals(emptySet<Long>(), CardBills.repeats(rows))
    }
}
