package org.librarysimplified.viewer.pdf.pdfjs

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.joda.time.DateTime
import org.librarysimplified.services.api.Services
import org.nypl.drm.core.ContentProtectionProvider
import org.nypl.simplified.accounts.api.AccountID
import org.nypl.simplified.accounts.database.api.AccountType
import org.nypl.simplified.bookmarks.api.BookmarkServiceType
import org.nypl.simplified.books.api.BookContentProtections
import org.nypl.simplified.books.api.BookDRMInformation
import org.nypl.simplified.books.api.BookFormat
import org.nypl.simplified.books.api.BookID
import org.nypl.simplified.books.api.bookmark.BookmarkKind
import org.nypl.simplified.books.api.bookmark.SerializedBookmarks
import org.nypl.simplified.books.api.bookmark.SerializedLocatorPage1
import org.nypl.simplified.feeds.api.FeedEntry
import org.nypl.simplified.feeds.api.FeedEntryBook
import org.nypl.simplified.profiles.controller.api.ProfilesControllerType
import org.nypl.simplified.threads.UIThread
import org.nypl.simplified.ui.screen.ScreenEdgeToEdgeFix
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.thepalaceproject.palace.diagnostics.api.DiagnosticCodes
import org.thepalaceproject.palace.diagnostics.api.DiagnosticsServiceType
import java.io.File
import java.net.ServerSocket
import java.util.ServiceLoader
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class PdfReaderActivity : AppCompatActivity() {
  companion object {
    /**
     * Factory method to start a [PdfReaderActivity]
     */
    fun startActivity(
      context: Activity,
      parameters: PdfReaderParameters,
    ) {
      PdfReaderModel.parameters = parameters
      context.startActivity(Intent(context, PdfReaderActivity::class.java))
    }
  }

  private val log: Logger =
    LoggerFactory.getLogger(PdfReaderActivity::class.java)

  private val backCallback =
    object : OnBackPressedCallback(true) {
      override fun handleOnBackPressed() {
        handleBackPressed()
      }
    }

  private val services =
    Services.serviceDirectory()
  private val bookmarkService =
    this.services.requireService(BookmarkServiceType::class.java)
  private val profilesController =
    this.services.requireService(ProfilesControllerType::class.java)

  private lateinit var toolbarTOC: View
  private lateinit var toolbarSettings: View
  private lateinit var toolbarBack: View
  private lateinit var toolbarText: TextView
  private lateinit var toolbar: ViewGroup
  private lateinit var account: AccountType
  private lateinit var accountId: AccountID
  private lateinit var bookFormat: BookFormat.BookFormatPDF
  private lateinit var bookID: BookID
  private lateinit var feedEntry: FeedEntryBook
  private lateinit var loadingBar: ProgressBar
  private lateinit var pdfReaderContainer: FrameLayout
  private lateinit var root: View
  private lateinit var webView: WebView

  private var backgroundThread: ExecutorService? = null
  private var pdfServer: PdfServer? = null
  private var isDestroyed = false
  private var isSidebarOpen = true
  private var isSettingsOpen: Boolean = false
  private var documentPageIndex: Int = 0

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    val paramsMaybe = PdfReaderModel.parameters
    if (paramsMaybe == null) {
      this.log.warn("PdfReaderActivity lacks parameters!")
      this.finish()
      return
    }
    val params = paramsMaybe

    this.setContentView(R.layout.pdfjs_reader)
    this.createToolbar(params.documentTitle)

    this.loadingBar = this.findViewById(R.id.pdf_loading_progress)
    this.accountId = params.accountId
    this.feedEntry = params.entry
    this.bookID = params.id

    try {
      this.account =
        this.profilesController
          .profileCurrent()
          .account(this.accountId)
    } catch (e: Exception) {
      this.log.debug("Unable to locate account: ", e)
      val diagnostics =
        this.services.requireService(DiagnosticsServiceType::class.java)
      diagnostics.report(
        code = DiagnosticCodes.PDF_BOOK_OPEN_FAILED,
        data =
          mapOf(
            Pair("Reason", "accountNotFound"),
            Pair("AccountInternalID", this.accountId.uuid.toString()),
            Pair("BookID", this.feedEntry.id),
            Pair("BookInternalID", this.bookID.value()),
            Pair("BookTitle", this.feedEntry.title),
            Pair(
              "BookPublisher",
              this.feedEntry.publisher
                .orEmpty(),
            ),
            Pair("BookDRM", params.drmInfo.kind.name),
          ),
        throwable = e,
      )
      this.finish()
      return
    }

    try {
      this.bookFormat =
        this.account.bookDatabase
          .entry(this.bookID)
          .book
          .findFormat(BookFormat.BookFormatPDF::class.java)!!
    } catch (e: Throwable) {
      this.log.debug("Unable to locate book format: ", e)
      val diagnostics =
        this.services.requireService(DiagnosticsServiceType::class.java)
      diagnostics.report(
        code = DiagnosticCodes.PDF_BOOK_OPEN_FAILED,
        data =
          mapOf(
            Pair("Reason", "formatNotFound"),
            Pair("AccountInternalID", this.accountId.uuid.toString()),
            Pair(
              "AccountProviderID",
              this.account.provider.id
                .toString(),
            ),
            Pair("BookID", this.feedEntry.id),
            Pair("BookInternalID", this.bookID.value()),
            Pair("BookTitle", this.feedEntry.title),
            Pair(
              "BookPublisher",
              this.feedEntry.publisher
                .orEmpty(),
            ),
            Pair("BookDRM", params.drmInfo.kind.name),
          ),
        throwable = e,
      )
      this.finish()
      return
    }

    this.backgroundThread =
      Executors.newFixedThreadPool(1)

    this.backgroundThread?.execute {
      this.restoreSavedPosition(
        params = params,
        isSavedInstanceStateNull = savedInstanceState == null,
      )
    }

    this.root = this.findViewById(R.id.pdf_root)
    ScreenEdgeToEdgeFix.edgeToEdge(this.root)

    this.onBackPressedDispatcher.addCallback(
      this,
      this.backCallback,
    )
  }

  private fun completeReaderSetup(
    params: PdfReaderParameters,
    isSavedInstanceStateNull: Boolean,
  ) {
    if (this.isDestroyed) {
      return
    }

    this.loadingBar.visibility = View.GONE

    if (isSavedInstanceStateNull) {
      this.createWebView()
      this.createPdfServer(params.drmInfo, params.pdfFile)
    }
  }

  private fun restoreSavedPosition(
    params: PdfReaderParameters,
    isSavedInstanceStateNull: Boolean,
  ) {
    val bookmarks =
      PdfReaderBookmarks.loadBookmarks(
        bookmarkService = this.bookmarkService,
        accountID = this.accountId,
        bookID = this.bookID,
      )

    val lastReadBookmark =
      bookmarks
        .filter { bookmark -> bookmark.kind == PdfBookmarkKind.LAST_READ }
        .firstOrNull()

    UIThread.runOnUIThread {
      try {
        if (lastReadBookmark != null) {
          this.documentPageIndex = lastReadBookmark.pageNumber
        } else {
          this.documentPageIndex = 1
        }
      } catch (e: Exception) {
        this.log.debug("Could not get lastReadLocation, defaulting to the 1st page", e)
      } finally {
        this.completeReaderSetup(
          params = params,
          isSavedInstanceStateNull = isSavedInstanceStateNull,
        )
      }
    }
  }

  private fun createToolbar(title: String) {
    this.toolbar =
      this.findViewById(R.id.pdfToolbar)
    this.toolbarText =
      this.toolbar.findViewById(R.id.pdfToolbarText)
    this.toolbarBack =
      this.toolbar.findViewById(R.id.pdfToolbarLogoTouch)
    this.toolbarSettings =
      this.toolbar.findViewById(R.id.pdfToolbarSettingsIconTouch)
    this.toolbarTOC =
      this.toolbar.findViewById(R.id.pdfToolbarTOCIconTouch)

    this.toolbarBack.setOnClickListener {
      this.finish()
    }
    this.toolbarSettings.setOnClickListener {
      this.onReaderMenuSettingsSelected()
    }
    this.toolbarTOC.setOnClickListener {
      this.onReaderMenuTOCSelected()
    }
    this.toolbarText.text = title
    this.toolbarBack.requestFocus()
  }

  private fun createWebView() {
    WebView.setWebContentsDebuggingEnabled(true)

    this.webView =
      WebView(this).apply {
        this.settings.javaScriptEnabled = true
      }
    this.webView.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES

    this.webView.addJavascriptInterface(
      object {
        @JavascriptInterface
        fun onPageChanged(pageIndex: Int) {
          this@PdfReaderActivity.onReaderPageChanged(pageIndex)
        }

        @JavascriptInterface
        fun onPageClick() {
          this@PdfReaderActivity.onReaderPageClick()
        }
      },
      "PDFListener",
    )

    /*
     * Disable long clicking when DRM exists.
     */

    when (this.bookFormat.drmInformation) {
      is BookDRMInformation.ACS,
      is BookDRMInformation.Boundless,
      is BookDRMInformation.LCP,
      -> {
        this.webView.isLongClickable = false
        this.webView.setOnLongClickListener {
          true
        }
      }

      BookDRMInformation.None -> {
        // Nothing required
      }
    }

    this.pdfReaderContainer = this.findViewById(R.id.pdf_reader_container)
    this.pdfReaderContainer.addView(this.webView)
  }

  private fun createPdfServer(
    drmInfo: BookDRMInformation,
    pdfFile: File,
  ) {
    val providers =
      ServiceLoader
        .load(ContentProtectionProvider::class.java)
        .toList()
    val profile =
      Services
        .serviceDirectory()
        .requireService(ProfilesControllerType::class.java)
        .profileCurrent()

    val contentProtections =
      BookContentProtections.create(
        context = this,
        contentProtectionProviders = providers,
        boundless = null,
        drmInfo = drmInfo,
        format = this.bookFormat,
        isLCPManualPassphraseEnabled = profile.preferences().isLCPManualPassphraseEnabled,
        onLCPDialogDismissed = {
          this.finish()
        },
      )

    // Create an immediately-closed socket to get a free port number.
    val ephemeralSocket = ServerSocket(0).apply { this.close() }

    this.lifecycleScope.launch(Dispatchers.IO) {
      val server =
        try {
          PdfServer.create(
            contentProtections = contentProtections,
            context = this@PdfReaderActivity.application,
            drmInfo = drmInfo,
            pdfFile = pdfFile,
            port = ephemeralSocket.localPort,
          )
        } catch (e: CancellationException) {
          throw e
        } catch (exception: Exception) {
          val diagnostics =
            this@PdfReaderActivity.services.requireService(DiagnosticsServiceType::class.java)
          diagnostics.report(
            code = DiagnosticCodes.PDF_BOOK_OPEN_FAILED,
            data =
              mapOf(
                Pair("Reason", "pdfServerCreateFailed"),
                Pair("AccountInternalID", this@PdfReaderActivity.accountId.uuid.toString()),
                Pair(
                  "AccountProviderID",
                  this@PdfReaderActivity
                    .account.provider.id
                    .toString(),
                ),
                Pair("BookID", this@PdfReaderActivity.feedEntry.id),
                Pair("BookInternalID", this@PdfReaderActivity.bookID.value()),
                Pair("BookTitle", this@PdfReaderActivity.feedEntry.title),
                Pair(
                  "BookPublisher",
                  this@PdfReaderActivity
                    .feedEntry
                    .publisher
                    .orEmpty(),
                ),
                Pair("BookDRM", drmInfo.kind.name),
              ),
            throwable = exception,
          )

          this@PdfReaderActivity.log.error("error: {}: ", exception.message ?: "", exception)

          if (isActive) {
            try {
              withContext(Dispatchers.Main) {
                if (isActive) {
                  MaterialAlertDialogBuilder(this@PdfReaderActivity)
                    .setTitle(exception.message ?: "")
                    .setMessage(exception.localizedMessage)
                    .setNegativeButton(R.string.Dismiss) { dialog, _ -> dialog.dismiss() }
                    .setOnDismissListener {
                      this@PdfReaderActivity.finish()
                    }.show()
                }
              }
            } catch (e: CancellationException) {
              // The activity was destroyed while switching to the main thread.
            }
          }

          return@launch
        }

      try {
        withContext(Dispatchers.Main) {
          this@PdfReaderActivity.pdfServer = server
          server.start()

          this@PdfReaderActivity.webView.loadUrl(
            "http://localhost:${server.port}/assets/pdf-viewer/viewer.html?file=%2Fbook.pdf#page=${this@PdfReaderActivity.documentPageIndex}",
          )
        }
      } catch (e: CancellationException) {
        // The activity was destroyed while the server was being created; the
        // main-thread work was never allowed to run. Stop the server so it is
        // not leaked (onDestroy has already run by this point).
        try {
          server.stop()
        } catch (t: Throwable) {
          this@PdfReaderActivity.log.debug("Failed to stop PDF server: ", t)
        }

        throw e
      }
    }
  }

  private fun onReaderMenuTOCSelected(): Boolean {
    this.toggleSidebar()
    return true
  }

  private fun toggleSidebar() {
    if (this::webView.isInitialized) {
      this.webView.evaluateJavascript("toggleSidebar()") { result ->
        this.isSidebarOpen = (result == "true")
        this.setSidebarButtonContentDescription()
      }
    }
  }

  private fun setSidebarButtonContentDescription() {
    if (this.isSidebarOpen) {
      this.toolbarTOC.contentDescription =
        this.resources.getString(R.string.accessibility_toc_close)
    } else {
      this.toolbarTOC.contentDescription =
        this.resources.getString(R.string.accessibility_toc_open)
    }
  }

  private fun onReaderMenuSettingsSelected(): Boolean {
    if (this::webView.isInitialized) {
      this.webView.evaluateJavascript("toggleSecondaryToolbar()") { result ->
        this.isSettingsOpen = (result == "true")
        this.setSettingsButtonContentDescription()
      }
    }
    return true
  }

  private fun setSettingsButtonContentDescription() {
    if (this.isSettingsOpen) {
      this.toolbarTOC.contentDescription =
        this.resources.getString(R.string.accessibility_settings_close)
    } else {
      this.toolbarTOC.contentDescription =
        this.resources.getString(R.string.accessibility_settings_open)
    }
  }

  override fun onDestroy() {
    this.isDestroyed = true

    try {
      this.pdfServer?.stop()
    } catch (e: Throwable) {
      this.log.debug("Failed to stop PDF server: ", e)
    }

    try {
      this.pdfReaderContainer.removeAllViews()
    } catch (e: Throwable) {
      this.log.debug("Failed to remove PDF views: ", e)
    }

    try {
      this.webView.destroy()
    } catch (e: Throwable) {
      this.log.debug("Failed to destroy web view: ", e)
    }

    try {
      this.backgroundThread?.shutdown()
    } catch (e: Throwable) {
      this.log.debug("Failed to destroy background thread: ", e)
    }

    super.onDestroy()
  }

  private fun handleBackPressed() {
    if (this.isSidebarOpen) {
      this.toggleSidebar()
    } else {
      this.finish()
    }
  }

  override fun onOptionsItemSelected(item: MenuItem): Boolean {
    if (item.itemId == android.R.id.home) {
      this.onBackPressed()
    }

    return super.onOptionsItemSelected(item)
  }

  private fun onReaderPageClick() {
    this.log.debug("onReaderPageClick")

    UIThread.runOnUIThread {
      if (this.supportActionBar?.isShowing == true) {
        this.supportActionBar?.hide()
      } else {
        this.supportActionBar?.show()
      }
    }
  }

  private fun onReaderPageChanged(pageIndex: Int) {
    this.log.debug("onReaderPageChanged {}", pageIndex)

    this.documentPageIndex = pageIndex

    val bookmark =
      SerializedBookmarks.createWithCurrentFormat(
        bookChapterProgress = 0.0,
        bookChapterTitle = "",
        bookProgress = 0.0,
        bookTitle = this.feedEntry.title,
        deviceID = PdfReaderDevices.deviceId(this.profilesController, this.bookID),
        kind = BookmarkKind.BookmarkLastReadLocation,
        location = SerializedLocatorPage1(pageIndex),
        opdsId = this.feedEntry.id,
        time = DateTime.now(),
        uri = null,
      )

    this.bookmarkService.bookmarkCreate(
      accountID = this.accountId,
      bookmark = bookmark,
      ignoreRemoteFailures = true,
    )
  }
}
