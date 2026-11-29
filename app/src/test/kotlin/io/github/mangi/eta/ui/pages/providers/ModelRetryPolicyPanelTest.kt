package io.github.mangi.eta.ui.pages.providers

import io.github.mangi.eta.agent.model.ModelRetryPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plain JVM tests over the pure validator / formatter helpers in [ModelRetryPolicyPanel.kt]. */
class ModelRetryPolicyPanelTest {

    private fun valid(raw: RetryRawInput): ModelRetryPolicy {
        val result = validateRetryInput(raw)
        assertTrue("expected Valid but was $result", result is RetryValidationResult.Valid)
        return (result as RetryValidationResult.Valid).policy
    }

    private fun invalid(raw: RetryRawInput): List<RetryValidationError> {
        val result = validateRetryInput(raw)
        assertTrue("expected Invalid but was $result", result is RetryValidationResult.Invalid)
        return (result as RetryValidationResult.Invalid).errors
    }

    // ---- validate: happy path and normalization -------------------------------------------------

    @Test
    fun acceptsDefaultPolicyAndKeepsItUnchanged() {
        val policy = valid(
            RetryRawInput(maxAttempts = "4", baseDelayMs = "2000", maxDelayMs = "8000", totalBudgetMs = "1214000"),
        )
        assertEquals(ModelRetryPolicy(), policy)
        assertEquals(4, policy.maxAttempts)
        assertEquals(2_000L, policy.baseDelayMs)
        assertEquals(8_000L, policy.maxDelayMs)
        assertEquals(1_214_000L, policy.totalBudgetMs)
    }

    @Test
    fun trimsWhitespaceAndParsesBareDigits() {
        val policy = valid(RetryRawInput(" 3 ", " 1000", "4000 ", " 60000"))
        assertEquals(3, policy.maxAttempts)
        assertEquals(1_000L, policy.baseDelayMs)
        assertEquals(4_000L, policy.maxDelayMs)
        assertEquals(60_000L, policy.totalBudgetMs)
    }

    @Test
    fun acceptsBoundaryValues() {
        // Lower bounds
        val low = valid(RetryRawInput("0", "0", "0", "1000"))
        assertEquals(0, low.maxAttempts)
        assertEquals(0L, low.baseDelayMs)
        assertEquals(0L, low.maxDelayMs)
        assertEquals(1_000L, low.totalBudgetMs)
        // Upper bounds
        val high = valid(RetryRawInput("11", "60000", "60000", "3600000"))
        assertEquals(11, high.maxAttempts)
        assertEquals(60_000L, high.baseDelayMs)
        assertEquals(60_000L, high.maxDelayMs)
        assertEquals(3_600_000L, high.totalBudgetMs)
    }

    @Test
    fun zeroAttemptsNormalizesToNeverRetry() {
        val policy = valid(RetryRawInput("0", "2000", "8000", "1214000"))
        // The maximum is 11 total attempts / 10 retries; zero disables replay.
        assertEquals(0, policy.maxAttempts)
        assertEquals(0, policy.maxRetries)
    }

    @Test
    fun toRawInputRoundTripsThroughValidate() {
        val original = ModelRetryPolicy(maxAttempts = 6, baseDelayMs = 1_500, maxDelayMs = 20_000, totalBudgetMs = 90_000)
        val policy = valid(original.toRawInput())
        assertEquals(original, policy)
        assertEquals(original.toRawInput(), policy.toRawInput())
    }

    // ---- validate: blank / non-numeric ---------------------------------------------------------

    @Test
    fun blankFieldsEachReportEmptyWithTheirOwnLabel() {
        val errors = invalid(RetryRawInput("", "", "", ""))
        assertEquals(
            listOf(
                RetryValidationError(RetryField.MAX_ATTEMPTS, RetryValidationMessage.EMPTY),
                RetryValidationError(RetryField.BASE_DELAY, RetryValidationMessage.EMPTY),
                RetryValidationError(RetryField.MAX_DELAY, RetryValidationMessage.EMPTY),
                RetryValidationError(RetryField.TOTAL_BUDGET, RetryValidationMessage.EMPTY),
            ),
            errors,
        )
    }

    @Test
    fun garbageIsRejectedAsEmptyNotCrash() {
        // toLongOrNull returns null for non-numeric / overflow, which the validator reports as EMPTY.
        val errors = invalid(RetryRawInput("abc", "1.5", "2000x", "99999999999999999999"))
        assertEquals(
            listOf(
                RetryValidationError(RetryField.MAX_ATTEMPTS, RetryValidationMessage.EMPTY),
                RetryValidationError(RetryField.BASE_DELAY, RetryValidationMessage.EMPTY),
                RetryValidationError(RetryField.MAX_DELAY, RetryValidationMessage.EMPTY),
                RetryValidationError(RetryField.TOTAL_BUDGET, RetryValidationMessage.EMPTY),
            ),
            errors,
        )
    }

    @Test
    fun negativeNumbersAreRangeErrorsEvenThoughTheUiFiltersTheMinusSign() {
        // The TextField strips non-digits, but the validator is a pure function and must not trust that.
        assertEquals(
            listOf(RetryValidationError(RetryField.MAX_ATTEMPTS, RetryValidationMessage.ATTEMPTS_RANGE)),
            invalid(RetryRawInput("-1", "2000", "8000", "1214000")),
        )
        assertEquals(
            listOf(RetryValidationError(RetryField.BASE_DELAY, RetryValidationMessage.DELAY_RANGE)),
            invalid(RetryRawInput("4", "-5", "8000", "1214000")),
        )
        assertEquals(
            listOf(RetryValidationError(RetryField.TOTAL_BUDGET, RetryValidationMessage.BUDGET_RANGE)),
            invalid(RetryRawInput("4", "2000", "8000", "-100")),
        )
    }

    // ---- validate: range violations -----------------------------------------------------------

    @Test
    fun attemptsAboveElevenAreRejectedWithoutSilentClamping() {
        for (attempts in listOf("12", "13")) {
            val errors = invalid(RetryRawInput(attempts, "2000", "8000", "1214000"))
            assertEquals(listOf(RetryValidationError(RetryField.MAX_ATTEMPTS, RetryValidationMessage.ATTEMPTS_RANGE)), errors)
        }
    }

    @Test
    fun everyAcceptedAttemptCountRoundTripsUnchanged() {
        for (attempts in 0..ModelRetryPolicy.MAX_ATTEMPTS) {
            val raw = RetryRawInput(attempts.toString(), "2000", "8000", "1214000")
            val policy = valid(raw)
            assertEquals(attempts, policy.maxAttempts)
            assertEquals(raw, policy.toRawInput())
            assertEquals((attempts - 1).coerceAtLeast(0), policy.maxRetries)
        }
    }

    @Test
    fun delaysOutsideZeroToSixtySecondsAreRejected() {
        val errors = invalid(RetryRawInput("4", "60001", "70000", "1214000"))
        assertEquals(
            listOf(
                RetryValidationError(RetryField.BASE_DELAY, RetryValidationMessage.DELAY_RANGE),
                RetryValidationError(RetryField.MAX_DELAY, RetryValidationMessage.DELAY_RANGE),
            ),
            errors,
        )
    }

    @Test
    fun budgetOutsideOneSecondToOneHourIsRejected() {
        assertEquals(
            listOf(RetryValidationError(RetryField.TOTAL_BUDGET, RetryValidationMessage.BUDGET_RANGE)),
            invalid(RetryRawInput("4", "2000", "8000", "999")),
        )
        assertEquals(
            listOf(RetryValidationError(RetryField.TOTAL_BUDGET, RetryValidationMessage.BUDGET_RANGE)),
            invalid(RetryRawInput("4", "2000", "8000", "3600001")),
        )
    }

    @Test
    fun maxDelayBelowBaseDelayIsRejectedOnTheMaxField() {
        val errors = invalid(RetryRawInput("4", "5000", "4000", "1214000"))
        assertEquals(listOf(RetryValidationError(RetryField.MAX_DELAY, RetryValidationMessage.MAX_BELOW_BASE)), errors)
    }

    @Test
    fun equalBaseAndMaxDelayIsValid() {
        val policy = valid(RetryRawInput("4", "3000", "3000", "1214000"))
        assertEquals(3_000L, policy.baseDelayMs)
        assertEquals(3_000L, policy.maxDelayMs)
    }

    @Test
    fun multipleErrorsAreReportedInFieldOrder() {
        val errors = invalid(RetryRawInput("99", "x", "1", "5"))
        assertEquals(
            listOf(
                RetryValidationError(RetryField.MAX_ATTEMPTS, RetryValidationMessage.ATTEMPTS_RANGE),
                RetryValidationError(RetryField.BASE_DELAY, RetryValidationMessage.EMPTY),
                RetryValidationError(RetryField.TOTAL_BUDGET, RetryValidationMessage.BUDGET_RANGE),
            ),
            errors,
        )
    }

    // ---- validation result is never an empty Invalid ------------------------------------------

    @Test
    fun validResultCarriesNormalizedPolicyNotRawNumbers() {
        // Raw values already inside range survive normalization byte-for-byte, proving no hidden clamping.
        val raw = RetryRawInput("5", "2500", "15000", "300000")
        val result = validateRetryInput(raw)
        assertTrue(result is RetryValidationResult.Valid)
        val policy = (result as RetryValidationResult.Valid).policy
        assertEquals(raw, policy.toRawInput())
        assertNotEquals(RetryValidationResult.Valid(policy.copy(maxAttempts = 4)), result)
    }

    // ---- estimated wait -----------------------------------------------------------------------

    @Test
    fun estimatedWaitSumsExponentialBackoffCappedAtMaxDelay() {
        // base 2s, max 8s, attempts 4 → retries 1..3: 2s, 4s, 8s = 14s
        val policy = ModelRetryPolicy(maxAttempts = 4, baseDelayMs = 2_000, maxDelayMs = 8_000, totalBudgetMs = 1_214_000)
        assertEquals(14_000L, estimatedRetryWaitMs(policy))
    }

    @Test
    fun estimatedWaitIsCappedByTotalBudget() {
        // 11 total attempts give 10 retries × 60s = 600s, capped by the 100s budget.
        val policy = ModelRetryPolicy(maxAttempts = 11, baseDelayMs = 60_000, maxDelayMs = 60_000, totalBudgetMs = 100_000)
        assertEquals(100_000L, estimatedRetryWaitMs(policy))
    }

    @Test
    fun estimatedWaitIsZeroWhenNoRetriesHappen() {
        val policy = ModelRetryPolicy(maxAttempts = 1, baseDelayMs = 2_000, maxDelayMs = 8_000, totalBudgetMs = 1_214_000)
        assertEquals(0L, estimatedRetryWaitMs(policy))
        val zeroAttempts = ModelRetryPolicy(maxAttempts = 0, baseDelayMs = 2_000, maxDelayMs = 8_000, totalBudgetMs = 1_214_000)
        assertEquals(0L, estimatedRetryWaitMs(zeroAttempts))
    }

    @Test
    fun estimatedWaitNormalizesBeforeComputing() {
        // Unnormalized input (attempts 99, base 999999) is clamped first; result stays within budget.
        val policy = ModelRetryPolicy(maxAttempts = 99, baseDelayMs = 999_999, maxDelayMs = 999_999, totalBudgetMs = 10_000)
        assertEquals(10_000L, estimatedRetryWaitMs(policy))
    }

    // ---- formatting ---------------------------------------------------------------------------

    @Test
    fun formatKeepsMillisecondsUnderOneSecond() {
        assertEquals("0 ms", formatRetryDuration(0))
        assertEquals("500 ms", formatRetryDuration(500))
        assertEquals("999 ms", formatRetryDuration(999))
    }

    @Test
    fun formatUsesWholeSecondsWhenExact() {
        assertEquals("1 s", formatRetryDuration(1_000))
        assertEquals("2 s", formatRetryDuration(2_000))
        assertEquals("14 s", formatRetryDuration(14_000))
        assertEquals("59 s", formatRetryDuration(59_000))
    }

    @Test
    fun formatUsesTenthsForFractionalUnits() {
        assertEquals("1.5 s", formatRetryDuration(1_500))
        assertEquals("2.3 s", formatRetryDuration(2_300))
        assertEquals("1.5 min", formatRetryDuration(90_000))
    }

    @Test
    fun formatUsesMinutesAndHours() {
        assertEquals("1 min", formatRetryDuration(60_000))
        assertEquals("20 min", formatRetryDuration(1_200_000))
        assertEquals("1.0 h", formatRetryDuration(3_600_000))
        assertEquals("1.5 h", formatRetryDuration(5_400_000))
    }

    @Test
    fun formatIsLocaleNeutral() {
        // Locale.ROOT so a device set to e.g. Locale.GERMANY never renders "1,5 s".
        val previous = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY)
            assertEquals("1.5 s", formatRetryDuration(1_500))
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }
}
