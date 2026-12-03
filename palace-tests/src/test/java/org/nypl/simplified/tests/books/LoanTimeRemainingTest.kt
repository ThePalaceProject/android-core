package org.nypl.simplified.tests.books

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test
import org.nypl.simplified.books.book_registry.LoanTimeRemaining

/**
 * Tests for the pure calendar-day computation used for loan time remaining.
 *
 * All cases inject [now] and [zone] explicitly, so the tests are deterministic and never read
 * the system clock or the system time zone.
 */
class LoanTimeRemainingTest {
  private val zone: ZoneId = ZoneId.of("America/New_York")

  private fun now(text: String): Instant {
    return ZonedDateTime.of(LocalDateTime.parse(text), this.zone).toInstant()
  }

  private fun due(text: String): OffsetDateTime {
    return ZonedDateTime.of(LocalDateTime.parse(text), this.zone).toOffsetDateTime()
  }

  /**
   * A freshly-borrowed loan reports the full period: calendar days from today until the due
   * date, regardless of the time of day.
   */
  @Test
  fun testFreshLoanReportsFullPeriod() {
    val result =
      LoanTimeRemaining.forLoan(
        dueDate = due("2025-01-15T09:30"),
        now = now("2025-01-01T10:00"),
        zone = this.zone,
      )

    assertEquals(LoanTimeRemaining.Days(14), result)
  }

  /**
   * A loan due tomorrow reports one day remaining.
   */
  @Test
  fun testTomorrowReportsOneDayRemaining() {
    val result =
      LoanTimeRemaining.forLoan(
        dueDate = due("2025-01-02T23:59"),
        now = now("2025-01-01T00:01"),
        zone = this.zone,
      )

    assertEquals(LoanTimeRemaining.Days(1), result)
  }

  /**
   * The due date locality is what counts: a due instant in one time zone is interpreted against
   * the local zone of the device.
   */
  @Test
  fun testDueDateInOffsetZoneInterpretedInDeviceZone() {
    // 2025-11-05T02:00Z is 2025-11-04T21:00 in America/New_York.
    val result =
      LoanTimeRemaining.forLoan(
        dueDate = OffsetDateTime.parse("2025-11-05T02:00:00Z"),
        now = now("2025-11-03T12:00"),
        zone = this.zone,
      )

    assertEquals(LoanTimeRemaining.Days(1), result)
  }

  /**
   * A loan that is due today reports "Due today", even when the due instant is many hours away.
   */
  @Test
  fun testDueToday() {
    val result =
      LoanTimeRemaining.forLoan(
        dueDate = due("2025-01-01T23:59"),
        now = now("2025-01-01T00:01"),
        zone = this.zone,
      )

    assertInstanceOf(
      LoanTimeRemaining.DueToday::class.java,
      result,
    )
  }

  /**
   * A loan due exactly at the start of tomorrow reports one day remaining (not zero).
   */
  @Test
  fun testDueExactlyAtMidnightTomorrow() {
    val result =
      LoanTimeRemaining.forLoan(
        dueDate = due("2025-01-02T00:00"),
        now = now("2025-01-01T23:59:59"),
        zone = this.zone,
      )

    assertEquals(LoanTimeRemaining.Days(1), result)
  }

  /**
   * The count decreases at local midnight, not at the time of day the loan was made.
   */
  @Test
  fun testCountDecreasesAtLocalMidnight() {
    val beforeMidnight =
      LoanTimeRemaining.forLoan(
        dueDate = due("2025-01-03T10:00"),
        now = now("2025-01-01T23:59"),
        zone = this.zone,
      )
    val afterMidnight =
      LoanTimeRemaining.forLoan(
        dueDate = due("2025-01-03T10:00"),
        now = now("2025-01-02T00:01"),
        zone = this.zone,
      )

    assertEquals(LoanTimeRemaining.Days(2), beforeMidnight)
    assertEquals(LoanTimeRemaining.Days(1), afterMidnight)
  }

  /**
   * The count is a calendar count, not a 24-hour count: a loan due one "calendar day" after a
   * DST transition reports one day remaining.
   */
  @Test
  fun testCountIsCalendarDaysAcrossDstTransition() {
    // DST starts in America/New_York on 2025-03-09: the day has 23 hours.
    val result =
      LoanTimeRemaining.forLoan(
        dueDate = due("2025-03-10T00:30"),
        now = now("2025-03-09T00:30"),
        zone = this.zone,
      )

    assertEquals(LoanTimeRemaining.Days(1), result)
  }

  /**
   * An overdue loan reports a negative count.
   */
  @Test
  fun testOverdueLoan() {
    val result =
      LoanTimeRemaining.forLoan(
        dueDate = due("2025-01-01T09:00"),
        now = now("2025-01-02T09:00"),
        zone = this.zone,
      )

    assertEquals(LoanTimeRemaining.Overdue(-1), result)
  }

  /**
   * A loan that just turned due (same local date) is not yet overdue.
   */
  @Test
  fun testExactlyDueToday() {
    val result =
      LoanTimeRemaining.forLoan(
        dueDate = due("2025-01-01T00:00"),
        now = now("2025-01-01T23:59"),
        zone = this.zone,
      )

    assertInstanceOf(
      LoanTimeRemaining.DueToday::class.java,
      result,
    )
  }

  /**
   * A loan with no known due date reports NoDueDate.
   */
  @Test
  fun testNoDueDate() {
    val result =
      LoanTimeRemaining.forLoan(
        dueDate = null,
        now = now("2025-01-01T10:00"),
        zone = this.zone,
      )

    assertInstanceOf(
      LoanTimeRemaining.NoDueDate::class.java,
      result,
    )
  }
}
