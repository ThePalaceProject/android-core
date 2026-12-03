package org.nypl.simplified.books.book_registry

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * The calendar days remaining on a library loan.
 *
 * The count is expressed in calendar days between the current date and the loan's due date, in a
 * given zone -- not in 24-hour periods. The count therefore tracks the user's local dates: it
 * decreases at midnight in the device's local zone, not 24 hours after the loan was created.
 *
 * This is a pure value type. It contains no UI resources, no display strings, and no references
 * to the Android framework; it performs no I/O and never reads the system clock or the system
 * time zone itself. The caller injects the instant ([now]) and the zone ([zone]), which makes the
 * computation fully deterministic and trivially testable.
 */
sealed class LoanTimeRemaining {
  /**
   * The loan has no known due date. The UI displays nothing for this case.
   */

  data object NoDueDate : LoanTimeRemaining()

  /**
   * The loan is due today -- the due date and the current date are the same calendar day.
   */

  data object DueToday : LoanTimeRemaining()

  /**
   * The loan has [days] calendar days remaining until the due date.
   *
   * @property days The number of calendar days from today until the due date. Must be at least 1.
   */

  data class Days(
    val days: Int,
  ) : LoanTimeRemaining() {
    init {
      require(days >= 1) { "Days must be >= 1, was $days" }
    }
  }

  /**
   * The loan is past its due date.
   *
   * @property days The number of calendar days from today until the due date. Must be at most -1.
   */

  data class Overdue(
    val days: Int,
  ) : LoanTimeRemaining() {
    init {
      require(days <= -1) { "Overdue must be <= -1, was $days" }
    }
  }

  companion object {
    /**
     * Computes the time remaining on a loan.
     *
     * @param dueDate The due date of the loan, or `null` if the loan has no known due date.
     * @param now The instant at which the count is computed. Injected so that tests are deterministic.
     * @param zone The zone in which "today" and the due date are interpreted. Usually the device's
     * local zone. Injected so that tests are deterministic.
     */
    fun forLoan(
      dueDate: OffsetDateTime?,
      now: Instant,
      zone: ZoneId,
    ): LoanTimeRemaining {
      if (dueDate == null) {
        return NoDueDate
      }

      val today = now.atZone(zone).toLocalDate()
      val due = dueDate.atZoneSameInstant(zone).toLocalDate()
      val diff = due.toEpochDay() - today.toEpochDay()

      if (diff == 0L) {
        return DueToday
      }

      if (diff > 0L) {
        return Days(diff.toInt())
      }

      return Overdue(diff.toInt())
    }
  }
}
