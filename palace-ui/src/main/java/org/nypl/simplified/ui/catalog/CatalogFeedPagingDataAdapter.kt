package org.nypl.simplified.ui.catalog

import android.view.LayoutInflater
import android.view.View
import android.view.View.GONE
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.paging.PagingDataAdapter
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.io7m.junreachable.UnreachableCodeException
import io.reactivex.disposables.Disposable
import org.librarysimplified.ui.R
import org.nypl.simplified.books.api.Book
import org.nypl.simplified.books.api.BookFormat
import org.nypl.simplified.books.api.FeedBookIDConversions
import org.nypl.simplified.books.book_registry.BookStatus
import org.nypl.simplified.books.book_registry.BookStatus.DownloadExternalAuthenticationInProgress
import org.nypl.simplified.books.book_registry.BookStatus.DownloadWaitingForExternalAuthentication
import org.nypl.simplified.books.book_registry.BookStatus.Downloading
import org.nypl.simplified.books.book_registry.BookStatus.FailedDownload
import org.nypl.simplified.books.book_registry.BookStatus.FailedDownloadBadCredentials
import org.nypl.simplified.books.book_registry.BookStatus.FailedLoan
import org.nypl.simplified.books.book_registry.BookStatus.FailedLoanBadCredentials
import org.nypl.simplified.books.book_registry.BookStatus.FailedRevoke
import org.nypl.simplified.books.book_registry.BookStatus.FailedRevokeBadCredentials
import org.nypl.simplified.books.book_registry.BookStatus.Held
import org.nypl.simplified.books.book_registry.BookStatus.Holdable
import org.nypl.simplified.books.book_registry.BookStatus.Loanable
import org.nypl.simplified.books.book_registry.BookStatus.Loaned
import org.nypl.simplified.books.book_registry.BookStatus.ReachedLoanLimit
import org.nypl.simplified.books.book_registry.BookStatus.RequestingDownload
import org.nypl.simplified.books.book_registry.BookStatus.RequestingLoan
import org.nypl.simplified.books.book_registry.BookStatus.RequestingRevoke
import org.nypl.simplified.books.book_registry.BookStatus.Revoked
import org.nypl.simplified.books.book_registry.BookStatusEvent.BookStatusEventChanged
import org.nypl.simplified.books.book_registry.BookWithStatus
import org.nypl.simplified.books.book_registry.LoanTimeRemaining
import org.nypl.simplified.feeds.api.FeedEntry
import org.nypl.simplified.feeds.api.FeedEntryBook
import org.nypl.simplified.feeds.api.FeedEntryCorrupt
import org.nypl.simplified.threads.UIThread
import org.nypl.simplified.ui.images.ImageLoader2Type
import org.nypl.simplified.ui.views.Views
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class CatalogFeedPagingDataAdapter(
  private val imageLoader: ImageLoader2Type,
  private val buttonCreator: CatalogButtons,
  private val registryEvents: CatalogBookRegistryEvents,
  private val callbacks: CatalogViewCallbacksType,
) : PagingDataAdapter<FeedEntry, CatalogFeedPagingDataAdapter.ViewHolder>(this.diffCallback) {
  companion object {
    private val loanEndFormatter =
      DateTimeFormatter.ofPattern("MMM d, yyyy")

    private val diffCallback =
      object : DiffUtil.ItemCallback<FeedEntry>() {
        override fun areContentsTheSame(
          oldItem: FeedEntry,
          newItem: FeedEntry,
        ): Boolean = oldItem == newItem

        override fun areItemsTheSame(
          oldItem: FeedEntry,
          newItem: FeedEntry,
        ): Boolean = oldItem.bookID == newItem.bookID
      }
  }

  inner class ViewHolder(
    private val view: View,
    private val callbacks: CatalogViewCallbacksType,
  ) : RecyclerView.ViewHolder(view) {
    private var subscription: Disposable? = null
    private var feedEntry: FeedEntry? = null

    private val buttonCreator =
      this@CatalogFeedPagingDataAdapter.buttonCreator

    private val idle =
      this.view.findViewById<ViewGroup>(R.id.bookCellIdle)
    private val corrupt =
      this.view.findViewById<ViewGroup>(R.id.bookCellCorrupt)
    private val error =
      this.view.findViewById<ViewGroup>(R.id.bookCellError)
    private val progress =
      this.view.findViewById<ViewGroup>(R.id.bookCellInProgress)

    private val idleCover =
      this.view.findViewById<ImageView>(R.id.bookCellIdleCover)
    private val idleCoverProgress =
      this.view.findViewById<ProgressBar>(R.id.bookCellIdleCoverProgress)
    private val idleTitle =
      this.idle.findViewById<TextView>(R.id.bookCellIdleTitle)
    private val idleTime =
      this.idle.findViewById<TextView>(R.id.bookCellIdleTime)
    private val idleTimeDays =
      this.idle.findViewById<TextView>(R.id.bookCellIdleTimeDays)
    private val idleAuthor =
      this.idle.findViewById<TextView>(R.id.bookCellIdleAuthor)
    private val idleButtons =
      this.idle.findViewById<ViewGroup>(R.id.bookCellIdleButtons)
    private val idleButtonPositive =
      this.idleButtons.findViewById<Button>(R.id.bookCellIdleButtonPositive)
    private val idleButtonNegative0 =
      this.idleButtons.findViewById<Button>(R.id.bookCellIdleButtonNegative0)

    private val progressProgress =
      this.view.findViewById<ProgressBar>(R.id.bookCellInProgressBar)
    private val progressText =
      this.view.findViewById<TextView>(R.id.bookCellInProgressTitle)

    private val errorTitle =
      this.error.findViewById<TextView>(R.id.bookCellErrorTitle)
    private val errorDismiss =
      this.error.findViewById<Button>(R.id.bookCellErrorButtonDismiss)
    private val errorDetails =
      this.error.findViewById<Button>(R.id.bookCellErrorButtonDetails)
    private val errorRetry =
      this.error.findViewById<Button>(R.id.bookCellErrorButtonRetry)

    fun unbind() {
      this.subscription?.dispose()
      this.feedEntry = null

      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, false)
      Views.setVisible(this.idle, false)
      Views.setVisible(this.progress, false)

      this.errorDetails.setOnClickListener(null)
      this.errorDismiss.setOnClickListener(null)
      this.errorRetry.setOnClickListener(null)
      this.idle.setOnClickListener(null)
      this.idleAuthor.text = null

      this.idleCover.contentDescription = null
      this.idleCover.setImageDrawable(null)
      this.idleCover.setOnClickListener(null)
      this.idleTitle.setOnClickListener(null)
      this.idleTitle.text = null
      this.progress.setOnClickListener(null)
      this.progressText.setOnClickListener(null)
    }

    fun bind(item: FeedEntry) {
      this.feedEntry = item
      Views.setVisible(this.progress, false)
      Views.setVisible(this.idle, true)
      Views.setVisible(this.error, false)
      Views.setVisible(this.corrupt, false)

      val targetHeight =
        this.view.resources.getDimensionPixelSize(R.dimen.catalogBookThumbnailHeight)
      val targetWidth = 0

      when (item) {
        is FeedEntryCorrupt -> {
          this.view.setOnClickListener {
            // Nothing!
          }
        }

        is FeedEntryBook -> {
          val bookID = FeedBookIDConversions.toBookID(item.bookID)

          this.subscription =
            this@CatalogFeedPagingDataAdapter
              .registryEvents.events
              .ofType(BookStatusEventChanged::class.java)
              .filter { event -> event.bookId == bookID }
              .subscribe { event -> this.onStatusChangedForFeedEntry(item) }

          for (v in listOf(this.view, this.idle, this.error, this.corrupt, this.progress)) {
            v.setOnClickListener { this.callbacks.onBookSelected(item) }
          }

          Views.setVisible(this.idleCover, false)
          Views.setVisible(this.idleCoverProgress, true)

          this.errorTitle.text = item.title
          this.idleTitle.text = item.title
          this.idleAuthor.text = item.authorsCommaSeparated
          this.idleTime.text = ""
          this.idleTimeDays.text = ""

          val f =
            this@CatalogFeedPagingDataAdapter.imageLoader.loadThumbnailInto(
              entry = item,
              imageView = this.idleCover,
              width = targetWidth,
              height = targetHeight,
            )

          f.thenAccept {
            UIThread.runOnUIThread {
              try {
                Views.setVisible(this.idleCover, true)
                Views.setVisible(this.idleCoverProgress, false)
              } catch (_: Throwable) {
                // Nothing we can do about this.
              }
            }
          }

          this.onStatusChangedForFeedEntry(item)
        }
      }
    }

    private fun onStatusChangedForFeedEntry(item: FeedEntryBook) {
      val status =
        CatalogBookStatus.create(
          this@CatalogFeedPagingDataAdapter.registryEvents.registry,
          item,
        )

      this.onStatusChanged(BookWithStatus(status.book, status.status))
    }

    private fun onStatusChanged(bookWithStatus: BookWithStatus) =
      when (val status = bookWithStatus.status) {
        is DownloadExternalAuthenticationInProgress -> {
          this.onStatusChangedDownloadExternalAuthenticationInProgress(bookWithStatus.book)
        }

        is DownloadWaitingForExternalAuthentication -> {
          this.onStatusDownloadWaitingForExternalAuthentication(bookWithStatus.book)
        }

        is Downloading -> {
          this.onBookStatusDownloading(bookWithStatus.book, status)
        }

        is FailedDownload -> {
          this.onBookStatusFailedDownload(bookWithStatus.book, status)
        }

        is FailedLoan -> {
          this.onBookStatusFailedLoan(bookWithStatus.book, status)
        }

        is FailedRevoke -> {
          this.onBookStatusFailedRevoke(bookWithStatus.book, status)
        }

        is Held.HeldInQueue -> {
          this.onBookStatusHeldInQueue(bookWithStatus.book, status)
        }

        is Held.HeldReady -> {
          this.onBookStatusHeldReady(bookWithStatus.book, status)
        }

        is Holdable -> {
          this.onBookStatusHoldable(bookWithStatus.book, status)
        }

        is Loanable -> {
          this.onBookStatusLoanable(bookWithStatus.book, status)
        }

        is Loaned.LoanedDownloaded -> {
          this.onBookStatusLoanedDownloaded(bookWithStatus.book, status)
        }

        is Loaned.LoanedNotDownloaded -> {
          this.onBookStatusLoanedNotDownloaded(bookWithStatus.book, status)
        }

        is ReachedLoanLimit -> {
          this.onBookStatusReachedLoanLimit(bookWithStatus.book, status)
        }

        is RequestingDownload -> {
          this.onBookStatusRequestingDownload(bookWithStatus.book, status)
        }

        is RequestingLoan -> {
          this.onBookStatusRequestingLoan(bookWithStatus.book, status)
        }

        is RequestingRevoke -> {
          this.onBookStatusRequestingRevoke(bookWithStatus.book, status)
        }

        is Revoked -> {
          this.onBookStatusRevoked(bookWithStatus.book, status)
        }

        is FailedLoanBadCredentials -> {
          this.onBookStatusFailedLoanBadCredentials(bookWithStatus.book, status)
        }

        is FailedRevokeBadCredentials -> {
          this.onBookStatusFailedRevokeBadCredentials(bookWithStatus.book, status)
        }

        is FailedDownloadBadCredentials -> {
          this.onBookStatusFailedDownloadBadCredentials(bookWithStatus.book, status)
        }
      }

    private fun onStatusDownloadWaitingForExternalAuthentication(book: Book) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, false)
      Views.setVisible(this.idle, false)
      Views.setVisible(this.progress, true)

      this.progressText.text = book.entry.title
      this.progressProgress.isIndeterminate = true
    }

    private fun onStatusChangedDownloadExternalAuthenticationInProgress(book: Book) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, false)
      Views.setVisible(this.idle, false)
      Views.setVisible(this.progress, true)

      this.progressText.text = book.entry.title
      this.progressProgress.isIndeterminate = true
    }

    private fun onBookStatusDownloading(
      book: Book,
      status: Downloading,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, false)
      Views.setVisible(this.idle, false)
      Views.setVisible(this.progress, true)

      this.progressText.text = book.entry.title

      val progressPercent = status.progressPercent?.toInt()
      if (progressPercent != null) {
        this.progressProgress.isIndeterminate = false
        this.progressProgress.progress = progressPercent
      } else {
        this.progressProgress.isIndeterminate = true
      }
    }

    private fun onBookStatusFailedDownload(
      book: Book,
      status: FailedDownload,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, true)
      Views.setVisible(this.idle, false)
      Views.setVisible(this.progress, false)

      this.errorDismiss.setOnClickListener {
        this.callbacks.onBookRequestDismissError(book)
      }
      this.errorDetails.setOnClickListener {
        this.callbacks.onErrorDetailsDisplayRequested(status.result)
      }
      this.errorRetry.setText(R.string.catalogRetry)
      this.errorRetry.setOnClickListener {
        this.onBookBorrow(book)
      }
    }

    private fun onBookStatusFailedDownloadBadCredentials(
      book: Book,
      status: FailedDownloadBadCredentials,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, true)
      Views.setVisible(this.idle, false)
      Views.setVisible(this.progress, false)

      this.errorDismiss.setOnClickListener {
        this.callbacks.onBookRequestDismissError(book)
      }
      this.errorDetails.setOnClickListener {
        this.callbacks.onErrorDetailsDisplayRequested(status.result)
      }
      this.errorRetry.setText(R.string.accountLogin)
      this.errorRetry.setOnClickListener {
        this.onBookBorrow(book)
      }
    }

    private fun onBookBorrow(book: Book) {
      this.callbacks.onBookRequestBorrow(
        CatalogBorrowParameters(
          accountID = book.account,
          bookID = book.id,
          entry = book.entry,
          samlDownloadContext = null,
        ),
      )
    }

    private fun onBookStatusFailedLoan(
      book: Book,
      status: FailedLoan,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, true)
      Views.setVisible(this.idle, false)
      Views.setVisible(this.progress, false)

      this.errorTitle.visibility = View.VISIBLE
      this.errorDismiss.setOnClickListener {
        this.callbacks.onBookRequestDismissError(book)
      }
      this.errorDetails.setOnClickListener {
        this.callbacks.onErrorDetailsDisplayRequested(status.result)
      }
      this.errorRetry.setText(R.string.catalogRetry)
      this.errorRetry.setOnClickListener {
        this.onBookBorrow(book)
      }
    }

    private fun onBookStatusFailedLoanBadCredentials(
      book: Book,
      status: FailedLoanBadCredentials,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, true)
      Views.setVisible(this.idle, false)
      Views.setVisible(this.progress, false)

      this.errorTitle.visibility = View.VISIBLE
      this.errorDismiss.setOnClickListener {
        this.callbacks.onBookRequestDismissError(book)
      }
      this.errorDetails.setOnClickListener {
        this.callbacks.onErrorDetailsDisplayRequested(status.result)
      }
      this.errorRetry.setText(R.string.accountLogin)
      this.errorRetry.setOnClickListener {
        this.onBookBorrow(book)
      }
    }

    private fun onBookStatusFailedRevoke(
      book: Book,
      status: FailedRevoke,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, true)
      Views.setVisible(this.idle, false)
      Views.setVisible(this.progress, false)

      this.errorTitle.visibility = View.VISIBLE
      this.errorDismiss.setOnClickListener {
        this.callbacks.onBookRequestDismissError(book)
      }
      this.errorDetails.setOnClickListener {
        this.callbacks.onErrorDetailsDisplayRequested(status.result)
      }
      this.errorRetry.setText(R.string.catalogRetry)
      this.errorRetry.setOnClickListener {
        this.callbacks.onBookRequestRevoke(book)
      }
    }

    private fun onBookStatusFailedRevokeBadCredentials(
      book: Book,
      status: FailedRevokeBadCredentials,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, true)
      Views.setVisible(this.idle, false)
      Views.setVisible(this.progress, false)

      this.errorTitle.visibility = View.VISIBLE
      this.errorDismiss.setOnClickListener {
        this.callbacks.onBookRequestDismissError(book)
      }
      this.errorDetails.setOnClickListener {
        this.callbacks.onErrorDetailsDisplayRequested(status.result)
      }
      this.errorRetry.setText(R.string.accountLogin)
      this.errorRetry.setOnClickListener {
        this.callbacks.onBookRequestRevoke(book)
      }
    }

    private fun onBookStatusHeldInQueue(
      book: Book,
      status: Held.HeldInQueue,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, false)
      Views.setVisible(this.idle, true)
      Views.setVisible(this.progress, false)
      this.hideIdleTime()

      if (status.isRevocable) {
        this.buttonCreator.setAsRevokeHoldButton(
          this.idleButtonPositive,
          onClick = {
            this.callbacks.onBookRequestRevoke(book)
          },
          title = book.entry.title,
        )
        Views.setVisible(this.idleButtonPositive, true)
      } else {
        Views.setVisible(this.idleButtonPositive, false)
      }
      Views.setVisible(this.idleButtonNegative0, false)

      val position = status.queuePosition
      if (position != null) {
        this.idleTime.text =
          this.idleTime.resources.getString(
            R.string.catalogBookAvailabilityHeldQueue,
            position,
          )
        this.idleTimeDays.text = ""
        Views.setVisible(this.idleTime, true)
      }
    }

    private fun onBookStatusHeldReady(
      book: Book,
      status: Held.HeldReady,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, false)
      Views.setVisible(this.idle, true)
      Views.setVisible(this.progress, false)
      this.hideIdleTime()

      this.buttonCreator.setAsBorrowButton(
        this.idleButtonPositive,
        onClick = {
          this.onBookBorrow(book)
        },
        title = book.entry.title,
      )
      Views.setVisible(this.idleButtonPositive, true)

      if (status.isRevocable) {
        this.buttonCreator.setAsRevokeLoanButton(
          this.idleButtonNegative0,
          onClick = {
            this.callbacks.onBookRequestRevoke(book)
          },
          title = book.entry.title,
        )
        Views.setVisible(this.idleButtonNegative0, true)
      } else {
        Views.setVisible(this.idleButtonNegative0, false)
      }
    }

    private fun onBookStatusHoldable(
      book: Book,
      status: Holdable,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, false)
      Views.setVisible(this.idle, true)
      Views.setVisible(this.progress, false)
      this.hideIdleTime()

      this.buttonCreator.setAsReserveButton(
        this.idleButtonPositive,
        onClick = {
          this.onBookBorrow(book)
        },
        title = book.entry.title,
      )
      Views.setVisible(this.idleButtonPositive, true)
      Views.setVisible(this.idleButtonNegative0, false)
    }

    private fun onBookStatusLoanable(
      book: Book,
      status: Loanable,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, false)
      Views.setVisible(this.idle, true)
      Views.setVisible(this.progress, false)
      this.hideIdleTime()

      this.buttonCreator.setAsBorrowButton(
        this.idleButtonPositive,
        onClick = {
          this.onBookBorrow(book)
        },
        title = book.entry.title,
      )
      Views.setVisible(this.idleButtonPositive, true)
      Views.setVisible(this.idleButtonNegative0, false)
    }

    private fun onBookStatusLoanedDownloaded(
      book: Book,
      status: Loaned.LoanedDownloaded,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, false)
      Views.setVisible(this.idle, true)
      Views.setVisible(this.progress, false)
      this.setIdleTime(this.getLoanDuration(book))

      when (val format = book.findPreferredFormat()) {
        is BookFormat.BookFormatPDF,
        is BookFormat.BookFormatEPUB,
        -> {
          this.buttonCreator.setAsReadButton(
            this.idleButtonPositive,
            onClick = {
              this.callbacks.onBookRequestViewerOpen(book, format)
            },
            title = book.entry.title,
          )
        }

        is BookFormat.BookFormatAudioBook -> {
          this.buttonCreator.setAsListenButton(
            this.idleButtonPositive,
            onClick = {
              this.callbacks.onBookRequestViewerOpen(book, format)
            },
            title = book.entry.title,
          )
        }

        null -> {
          this.buttonCreator.setAsReadButton(
            this.idleButtonPositive,
            onClick = {
              // XXX: Can this even happen?
            },
            title = book.entry.title,
          )
        }
      }
      Views.setVisible(this.idleButtonPositive, true)

      if (this.callbacks.onIsBookReturnable(book)) {
        this.buttonCreator.setAsRevokeLoanButton(
          this.idleButtonNegative0,
          onClick = {
            this.callbacks.onBookRequestRevoke(book)
          },
          title = book.entry.title,
        )
        Views.setVisible(this.idleButtonNegative0, true)
      } else if (this.callbacks.onIsBookDeletable(book)) {
        this.buttonCreator.setAsRevokeLoanButton(
          this.idleButtonNegative0,
          onClick = {
            this.callbacks.onBookRequestDelete(book)
          },
          title = book.entry.title,
        )
        Views.setVisible(this.idleButtonNegative0, true)
      } else {
        Views.setVisible(this.idleButtonNegative0, false)
      }
    }

    private fun setIdleTime(loanDuration: OffsetDateTime?) {
      if (loanDuration == null) {
        this.hideIdleTime()
        return
      }

      val zone = ZoneId.systemDefault()
      val now = Instant.now()

      this.idleTime.text =
        this.idleTime.resources.getString(
          R.string.catalogBookCellBorrowingUntil,
          loanDuration.atZoneSameInstant(zone).toLocalDate().format(loanEndFormatter),
        )

      val remaining = LoanTimeRemaining.forLoan(loanDuration, now, zone)
      this.idleTimeDays.text = this.daysRemainingText(remaining)

      Views.setVisible(this.idleTime, true)
      Views.setVisible(this.idleTimeDays, true)
    }

    private fun daysRemainingText(remaining: LoanTimeRemaining): String {
      return when (remaining) {
        is LoanTimeRemaining.DueToday -> {
          this.idleTime.resources.getString(R.string.catalogBookBorrowingDueToday)
        }

        is LoanTimeRemaining.Days -> {
          this.idleTime.resources.getString(
            R.string.catalogBookCellBorrowingDays,
            remaining.days,
          )
        }

        is LoanTimeRemaining.Overdue -> {
          this.idleTime.resources.getString(
            R.string.catalogBookCellBorrowingDays,
            remaining.days,
          )
        }

        is LoanTimeRemaining.NoDueDate -> {
          /*
           * Unreachable: loans with no due date return before reaching the days
           * computation (see setIdleTime).
           */

          throw UnreachableCodeException()
        }
      }
    }

    private fun hideIdleTime() {
      this.idleTime.text = ""
      this.idleTime.visibility = GONE
      this.idleTimeDays.text = ""
      this.idleTimeDays.visibility = GONE
    }

    private fun onBookStatusLoanedNotDownloaded(
      book: Book,
      status: Loaned.LoanedNotDownloaded,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, false)
      Views.setVisible(this.idle, true)
      Views.setVisible(this.progress, false)
      this.setIdleTime(this.getLoanDuration(book))

      this.buttonCreator.setAsDownloadButton(
        this.idleButtonPositive,
        onClick = {
          this.onBookBorrow(book)
        },
        title = book.entry.title,
      )
      Views.setVisible(this.idleButtonPositive, true)

      if (this.callbacks.onIsBookReturnable(book)) {
        this.buttonCreator.setAsRevokeLoanButton(
          this.idleButtonNegative0,
          onClick = {
            this.callbacks.onBookRequestRevoke(book)
          },
          title = book.entry.title,
        )
        Views.setVisible(this.idleButtonNegative0, true)
      } else if (this.callbacks.onIsBookDeletable(book)) {
        this.buttonCreator.setAsRevokeLoanButton(
          this.idleButtonNegative0,
          onClick = {
            this.callbacks.onBookRequestDelete(book)
          },
          title = book.entry.title,
        )
        Views.setVisible(this.idleButtonNegative0, true)
      } else {
        Views.setVisible(this.idleButtonNegative0, false)
      }
    }

    private fun onBookStatusReachedLoanLimit(
      book: Book,
      status: ReachedLoanLimit,
    ) {
      MaterialAlertDialogBuilder(this.view.context)
        .setTitle(R.string.bookReachedLoanLimitDialogTitle)
        .setMessage(R.string.bookReachedLoanLimitDialogMessage)
        .setPositiveButton(R.string.bookReachedLoanLimitDialogButton) { dialog, _ -> dialog.dismiss() }
        .create()
        .show()
    }

    private fun onBookStatusRequestingDownload(
      book: Book,
      status: RequestingDownload,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, false)
      Views.setVisible(this.idle, false)
      Views.setVisible(this.progress, true)

      this.progressText.text = book.entry.title
      this.progressProgress.isIndeterminate = true
    }

    private fun onBookStatusRequestingRevoke(
      book: Book,
      status: RequestingRevoke,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, false)
      Views.setVisible(this.idle, false)
      Views.setVisible(this.progress, true)

      this.progressText.text = book.entry.title
      this.progressProgress.isIndeterminate = true
    }

    private fun onBookStatusRequestingLoan(
      book: Book,
      status: RequestingLoan,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, false)
      Views.setVisible(this.idle, false)
      Views.setVisible(this.progress, true)

      this.progressText.text = book.entry.title
      this.progressProgress.isIndeterminate = true
    }

    private fun onBookStatusRevoked(
      book: Book,
      status: Revoked,
    ) {
      Views.setVisible(this.corrupt, false)
      Views.setVisible(this.error, false)
      Views.setVisible(this.idle, true)
      Views.setVisible(this.progress, false)
    }

    private fun getLoanDuration(book: Book): OffsetDateTime? {
      val status = BookStatus.fromBook(book)

      if (status is Loaned.LoanedDownloaded) {
        return status.loanExpiryDate
      }

      if (status is Loaned.LoanedNotDownloaded) {
        return status.loanExpiryDate
      }

      return null
    }
  }

  override fun onCreateViewHolder(
    parent: ViewGroup,
    viewType: Int,
  ): ViewHolder {
    val view =
      LayoutInflater
        .from(parent.context)
        .inflate(R.layout.book_cell, parent, false)

    return this.ViewHolder(view, this.callbacks)
  }

  override fun onViewRecycled(holder: ViewHolder) {
    holder.unbind()
  }

  override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
    // Nothing yet.
  }

  override fun onBindViewHolder(
    holder: ViewHolder,
    position: Int,
  ) {
    val item = this.getItem(position)
    if (item != null) {
      holder.bind(item)
    }
  }
}
