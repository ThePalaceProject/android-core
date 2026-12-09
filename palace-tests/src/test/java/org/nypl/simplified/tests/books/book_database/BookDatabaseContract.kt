package org.nypl.simplified.tests.books.book_database

import org.nypl.simplified.feeds.api.FeedEntryBook
import org.nypl.simplified.feeds.opds12.OPDS12FeedConverter

import android.app.Application
import android.content.Context
import one.irradia.mime.api.MIMEType
import one.irradia.mime.vanilla.MIMEParser
import org.joda.time.DateTime
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.librarysimplified.http.api.LSHTTPClientConfiguration
import org.librarysimplified.http.api.LSHTTPClientType
import org.librarysimplified.http.api.LSHTTPNetworkAccess
import org.librarysimplified.http.vanilla.LSHTTPClients
import org.mockito.Mockito
import org.nypl.drm.core.AdobeAdeptLoan
import org.nypl.drm.core.AdobeLoanID
import org.nypl.simplified.books.api.Book
import org.nypl.simplified.books.api.BookDRMKind
import org.nypl.simplified.books.api.BookFormat.BookFormatAudioBook
import org.nypl.simplified.books.api.BookFormat.BookFormatEPUB
import org.nypl.simplified.books.api.BookFormat.BookFormatPDF
import org.nypl.simplified.books.api.BookID
import org.nypl.simplified.books.api.bookmark.BookmarkKind
import org.nypl.simplified.books.api.bookmark.SerializedBookmark20210828
import org.nypl.simplified.books.api.bookmark.SerializedLocatorAudioBookTime1
import org.nypl.simplified.books.book_database.BookDRMInformationHandleACS
import org.nypl.simplified.books.book_database.BookDRMInformationHandleNone
import org.nypl.simplified.books.book_database.BookDatabase
import org.nypl.simplified.books.book_database.api.BookDatabaseEntryFormatHandle
import org.nypl.simplified.books.book_database.api.BookDatabaseEntryFormatHandle.BookDatabaseEntryFormatHandleAudioBook
import org.nypl.simplified.books.book_database.api.BookDatabaseEntryFormatHandle.BookDatabaseEntryFormatHandleEPUB
import org.nypl.simplified.books.book_database.api.BookDatabaseEntryFormatHandle.BookDatabaseEntryFormatHandlePDF
import org.nypl.simplified.books.book_database.api.BookDatabaseException
import org.nypl.simplified.books.book_database.api.BookDatabaseEntryType
import org.nypl.simplified.files.DirectoryUtilities
import org.nypl.simplified.links.Link
import org.nypl.simplified.opds.core.OPDSAcquisition
import org.nypl.simplified.opds.core.OPDSAcquisitionFeedEntry
import org.nypl.simplified.opds.core.OPDSAvailabilityOpenAccess
import org.nypl.simplified.opds.core.OPDSIndirectAcquisition
import org.nypl.simplified.feeds.opds12.FeedEntryParser
import org.nypl.simplified.opds.core.OPDSJSONParser
import org.nypl.simplified.feeds.opds12.FeedEntrySerializer
import org.nypl.simplified.opds.core.OPDSJSONSerializer
import org.nypl.simplified.tests.books.BookFormatsTesting
import org.slf4j.LoggerFactory
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.util.UUID

abstract class BookDatabaseContract {

  private val logger =
    LoggerFactory.getLogger(BookDatabaseContract::class.java)
  private val accountID =
    org.nypl.simplified.accounts.api.AccountID(UUID.fromString("46d17029-14ba-4e34-bcaa-def02713575a"))

  protected abstract fun context(): Application

  private lateinit var httpClient: LSHTTPClientType

  @BeforeEach
  fun testSetup()
  {
    this.httpClient =
      LSHTTPClients()
        .create(
          context = Mockito.mock(Context::class.java),
          configuration = LSHTTPClientConfiguration(
            applicationName = "org.thepalaceproject.tests",
            applicationVersion = "1.0.0",
            networkAccess = LSHTTPNetworkAccess
          )
        )
  }

  /**
   * Opening an empty database works.
   */

  @Test
  fun testOpenEmpty() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())

    val directory = DirectoryUtilities.directoryCreateTemporary()
    val database =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )
    Assertions.assertEquals(0L, database.books().size.toLong())
  }

  /**
   * Creating and reopening an empty database works.
   */

  @Test
  fun testOpenCreateReopen() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())
    val directory = DirectoryUtilities.directoryCreateTemporary()
    val database0 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    val entry0 =
OPDS12FeedConverter.convertEntry(this.accountID, OPDSAcquisitionFeedEntry.newBuilder(
        "a",
        "Title",
        DateTime.now(),
        OPDSAvailabilityOpenAccess.get(null)
      )
        .build())

    val entry1 =
OPDS12FeedConverter.convertEntry(this.accountID, OPDSAcquisitionFeedEntry.newBuilder(
        "b",
        "Title",
        DateTime.now(),
        OPDSAvailabilityOpenAccess.get(null)
      )
        .build())

    val entry2 =
OPDS12FeedConverter.convertEntry(this.accountID, OPDSAcquisitionFeedEntry.newBuilder(
        "c",
        "Title",
        DateTime.now(),
        OPDSAvailabilityOpenAccess.get(null)
      )
        .build())

    val id0 = BookID.create("a")
    database0.createOrUpdate(id0, entry0)
    val id1 = BookID.create("b")
    database0.createOrUpdate(id1, entry1)
    val id2 = BookID.create("c")
    database0.createOrUpdate(id2, entry2)

    val database1 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    Assertions.assertEquals(3, database1.books().size.toLong())
    Assertions.assertTrue(database1.books().contains(id0))
    Assertions.assertTrue(database1.books().contains(id1))
    Assertions.assertTrue(database1.books().contains(id2))
    Assertions.assertEquals(database1.entry(id0).book.id.value(), entry0.id)
    Assertions.assertEquals(database1.entry(id1).book.id.value(), entry1.id)
    Assertions.assertEquals(database1.entry(id2).book.id.value(), entry2.id)
  }

  /**
   * A corrupt book entry is skipped, the rest of the database still opens.
   *
   * @throws Exception On errors
   */

  @Test
  fun testOpenSkipsCorruptBook() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())
    val directory = DirectoryUtilities.directoryCreateTemporary()

    val database0 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    val entry0 =
      OPDS12FeedConverter.convertEntry(this.accountID, OPDSAcquisitionFeedEntry.newBuilder(
          "a",
          "Title",
          DateTime.now(),
          OPDSAvailabilityOpenAccess.get(null)
        )
          .build())

    val entry1 =
      OPDS12FeedConverter.convertEntry(this.accountID, OPDSAcquisitionFeedEntry.newBuilder(
          "b",
          "Title",
          DateTime.now(),
          OPDSAvailabilityOpenAccess.get(null)
        )
          .build())

    val id0 = BookID.create("a")
    database0.createOrUpdate(id0, entry0)
    val id1 = BookID.create("b")
    database0.createOrUpdate(id1, entry1)

    val fileMeta = File(File(directory, "a"), "meta.json")
    fileMeta.writeText("this is not valid JSON")

    val database1 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    Assertions.assertFalse(database1.books().contains(id0))
    Assertions.assertTrue(database1.books().contains(id1))
    Assertions.assertEquals(1L, database1.books().size.toLong())
  }

  /**
   * Opening a database whose directory is not a directory throws.
   *
   * @throws Exception On errors
   */

  @Test
  fun testOpenNotADirectory() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())
    val file = File.createTempFile("book-database", ".tmp")
    try {
      Assertions.assertThrows(BookDatabaseException::class.java) {
        BookDatabase.open(context = context(),
          parser = parser,
          serializer = serializer,
          formats = BookFormatsTesting.supportsEverything,
          owner = accountID,
          directory = file,
          httpClient = this.httpClient
        )
      }
    } finally {
      file.delete()
    }
  }

  /**
   * Creating and deleting a database entry works.
   */

  @Test
  fun testOpenCreateDelete() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())

    val directory = DirectoryUtilities.directoryCreateTemporary()
    val db0 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    val entry0 =
OPDS12FeedConverter.convertEntry(this.accountID, OPDSAcquisitionFeedEntry.newBuilder(
        "a",
        "Title",
        DateTime.now(),
        OPDSAvailabilityOpenAccess.get(null)
      )
        .build())

    val id0 = BookID.create("a")
    val dbEntry = db0.createOrUpdate(id0, entry0)
    Assertions.assertEquals(1, db0.books().size.toLong())
    dbEntry.delete()
    Assertions.assertEquals(0, db0.books().size.toLong())
  }

  /**
   * Creating and reopening an empty database works.
   */

  @Test
  fun testEntrySetCover() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())
    val directory = DirectoryUtilities.directoryCreateTemporary()
    val database0 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    val feedEntry: OPDSAcquisitionFeedEntry = this.acquisitionFeedEntryWithEPUB()
    val bookID = BookID.create("abcd")
    val databaseEntry0 = database0.createOrUpdate(bookID, OPDS12FeedConverter.convertEntry(this.accountID, feedEntry))

    val book0 = databaseEntry0.book
    Assertions.assertEquals(null, book0.cover)

    databaseEntry0.setCover(copyToTempFile("/org/nypl/simplified/tests/books/empty.jpg"))
    val book1 = databaseEntry0.book
    val cover = book1.cover!!
    Assertions.assertTrue(cover.isFile)
  }

  /**
   * Updating a book entry preserves the cover and thumbnail.
   *
   * @throws Exception On errors
   */

  @Test
  fun testEntryUpdatePreservesCoverAndThumbnail() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())
    val directory = DirectoryUtilities.directoryCreateTemporary()
    val database0 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    val feedEntry: OPDSAcquisitionFeedEntry = this.acquisitionFeedEntryWithEPUB()
    val bookID = BookID.create("abcd")
    val databaseEntry0 = database0.createOrUpdate(bookID, OPDS12FeedConverter.convertEntry(this.accountID, feedEntry))

    databaseEntry0.setCover(copyToTempFile("/org/nypl/simplified/tests/books/empty.jpg"))
    databaseEntry0.setThumbnail(copyToTempFile("/org/nypl/simplified/tests/books/empty.jpg"))

    val databaseEntry1 = database0.createOrUpdate(bookID, OPDS12FeedConverter.convertEntry(this.accountID, feedEntry))

    val cover = databaseEntry1.book.cover
    Assertions.assertNotNull(cover)
    Assertions.assertTrue(cover!!.isFile)

    val thumb = databaseEntry1.book.thumbnail
    Assertions.assertNotNull(thumb)
    Assertions.assertTrue(thumb!!.isFile)
  }

  /**
   * Creating a book database entry for a feed that contains an EPUB acquisition results in an
   * EPUB format. Reopening the database shows that the data is preserved.
   *
   * @throws Exception On errors
   */

  @Test
  fun testEntryHasEPUBFormat() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())
    val directory = DirectoryUtilities.directoryCreateTemporary()
    val database0 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    val feedEntry: OPDSAcquisitionFeedEntry = this.acquisitionFeedEntryWithEPUB()
    val bookID = BookID.create("abcd")
    val databaseEntry0 = database0.createOrUpdate(bookID, OPDS12FeedConverter.convertEntry(this.accountID, feedEntry))

    val book0: Book = this.run {
      val formatHandle0 =
        databaseEntry0.findFormatHandle(BookDatabaseEntryFormatHandleEPUB::class.java)

      Assertions.assertTrue(formatHandle0 != null, "Format is present")

      this.checkOtherFormatsAreNotPresent(
        databaseEntry0, BookDatabaseEntryFormatHandleEPUB::class.java
      )

      val epubFormat = databaseEntry0.book.findFormat(BookFormatEPUB::class.java)
      Assertions.assertTrue(epubFormat != null, "Format is present")

      epubFormat!!
      Assertions.assertTrue(epubFormat.file == null, "No book data")
      Assertions.assertFalse(epubFormat.isDownloaded, "Book is not downloaded")

      Assertions.assertEquals(
        formatHandle0,
        databaseEntry0.findFormatHandleForContentType(mimeOf("application/epub+zip"))
      )
      Assertions.assertEquals(
        null,
        databaseEntry0.findFormatHandleForContentType(mimeOf("application/not-a-supported-format"))
      )

      databaseEntry0.book
    }

    val database1 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )
    val databaseEntry1 = database1.entry(bookID)

    val book1: Book = this.run {
      val formatHandle1 =
        databaseEntry1.findFormatHandle(BookDatabaseEntryFormatHandleEPUB::class.java)

      Assertions.assertTrue(formatHandle1 != null, "Format is present")

      this.checkOtherFormatsAreNotPresent(
        databaseEntry1, BookDatabaseEntryFormatHandleEPUB::class.java
      )

      val epubFormat = databaseEntry1.book.findFormat(BookFormatEPUB::class.java)
      Assertions.assertTrue(epubFormat != null, "Format is present")

      epubFormat!!
      Assertions.assertTrue(epubFormat.file == null, "No book data")
      Assertions.assertFalse(epubFormat.isDownloaded, "Book is not downloaded")

      Assertions.assertEquals(
        formatHandle1,
        databaseEntry1.findFormatHandleForContentType(mimeOf("application/epub+zip"))
      )
      Assertions.assertEquals(
        null,
        databaseEntry1.findFormatHandleForContentType(mimeOf("application/not-a-supported-format"))
      )

      databaseEntry1.book
    }

    this.compareBooks(book0, book1)
  }

  /**
   * Creating a book database entry for a feed that contains a PDF acquisition results in an
   * PDF format.
   *
   * @throws Exception On errors
   */

  @Test
  fun testEntryHasPDFFormat() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())
    val directory = DirectoryUtilities.directoryCreateTemporary()
    val database0 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    val feedEntry: OPDSAcquisitionFeedEntry = this.acquisitionFeedEntryWithPDF()
    val bookID = BookID.create("abcd")
    val databaseEntry0 = database0.createOrUpdate(bookID, OPDS12FeedConverter.convertEntry(this.accountID, feedEntry))

    val book0: Book = this.run {
      val formatHandle0 =
        databaseEntry0.findFormatHandle(BookDatabaseEntryFormatHandlePDF::class.java)

      Assertions.assertTrue(formatHandle0 != null, "Format is present")

      this.checkOtherFormatsAreNotPresent(
        databaseEntry0, BookDatabaseEntryFormatHandlePDF::class.java
      )

      val pdfFormat = databaseEntry0.book.findFormat(BookFormatPDF::class.java)
      Assertions.assertTrue(pdfFormat != null, "Format is present")

      pdfFormat!!
      Assertions.assertTrue(pdfFormat.file == null, "No book data")
      Assertions.assertFalse(pdfFormat.isDownloaded, "Book is not downloaded")

      Assertions.assertEquals(
        formatHandle0,
        databaseEntry0.findFormatHandleForContentType(mimeOf("application/pdf"))
      )
      Assertions.assertEquals(
        null,
        databaseEntry0.findFormatHandleForContentType(mimeOf("application/not-a-supported-format"))
      )

      databaseEntry0.book
    }

    val database1 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )
    val databaseEntry1 = database1.entry(bookID)

    val book1: Book = this.run {
      val formatHandle1 =
        databaseEntry1.findFormatHandle(BookDatabaseEntryFormatHandlePDF::class.java)

      Assertions.assertTrue(formatHandle1 != null, "Format is present")

      this.checkOtherFormatsAreNotPresent(
        databaseEntry1, BookDatabaseEntryFormatHandlePDF::class.java
      )

      val pdfFormat = databaseEntry1.book.findFormat(BookFormatPDF::class.java)
      Assertions.assertTrue(pdfFormat != null, "Format is present")

      pdfFormat!!
      Assertions.assertTrue(pdfFormat.file == null, "No book data")
      Assertions.assertFalse(pdfFormat.isDownloaded, "Book is not downloaded")

      Assertions.assertEquals(
        formatHandle1,
        databaseEntry1.findFormatHandleForContentType(mimeOf("application/pdf"))
      )
      Assertions.assertEquals(
        null,
        databaseEntry1.findFormatHandleForContentType(mimeOf("application/not-a-supported-format"))
      )

      databaseEntry1.book
    }

    this.compareBooks(book0, book1)
  }

  /**
   * Creating a book database entry for a feed that contains an audio book acquisition results in an
   * audio book format.
   *
   * @throws Exception On errors
   */

  @Test
  fun testEntryHasAudioBookFormat() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())
    val directory = DirectoryUtilities.directoryCreateTemporary()
    val database0 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    val feedEntry: OPDSAcquisitionFeedEntry = this.acquisitionFeedEntryWithAudioBook()
    val bookID = BookID.create("abcd")
    val databaseEntry0 = database0.createOrUpdate(bookID, OPDS12FeedConverter.convertEntry(this.accountID, feedEntry))

    val book0: Book = this.run {
      val formatHandle0 =
        databaseEntry0.findFormatHandle(BookDatabaseEntryFormatHandleAudioBook::class.java)

      Assertions.assertTrue(formatHandle0 != null, "Format is present")

      this.checkOtherFormatsAreNotPresent(
        databaseEntry0, BookDatabaseEntryFormatHandleAudioBook::class.java
      )

      val audioFormat = databaseEntry0.book.findFormat(BookFormatAudioBook::class.java)
      Assertions.assertTrue(audioFormat != null, "Format is present")

      audioFormat!!
      Assertions.assertTrue(audioFormat.lastReadLocation == null, "No position")
      Assertions.assertTrue(audioFormat.manifest == null, "No manifest")

      Assertions.assertEquals(
        formatHandle0,
        databaseEntry0.findFormatHandleForContentType(mimeOf("application/audiobook+json"))
      )
      Assertions.assertEquals(
        null,
        databaseEntry0.findFormatHandleForContentType(mimeOf("application/not-a-supported-format"))
      )

      databaseEntry0.book
    }

    val database1 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )
    val databaseEntry1 = database1.entry(bookID)

    val book1: Book = this.run {
      val formatHandle1 =
        databaseEntry1.findFormatHandle(BookDatabaseEntryFormatHandleAudioBook::class.java)

      Assertions.assertTrue(formatHandle1 != null, "Format is present")

      this.checkOtherFormatsAreNotPresent(
        databaseEntry1, BookDatabaseEntryFormatHandleAudioBook::class.java
      )

      val audioFormat = databaseEntry1.book.findFormat(BookFormatAudioBook::class.java)
      Assertions.assertTrue(audioFormat != null, "Format is present")

      audioFormat!!
      Assertions.assertTrue(audioFormat.lastReadLocation == null, "No position")
      Assertions.assertTrue(audioFormat.manifest == null, "No manifest")

      Assertions.assertEquals(
        formatHandle1,
        databaseEntry1.findFormatHandleForContentType(mimeOf("application/audiobook+json"))
      )
      Assertions.assertEquals(
        null,
        databaseEntry1.findFormatHandleForContentType(mimeOf("application/not-a-supported-format"))
      )

      databaseEntry1.book
    }

    this.compareBooks(book0, book1)
  }

  /**
   * Creating a book database entry with an audio book format, and copying in a book and then
   * deleting the local book data repeatedly, works.
   *
   * @throws Exception On errors
   */

  @Test
  fun testEntryAudioBookCopyDeleteRepeatedly() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())
    val directory = DirectoryUtilities.directoryCreateTemporary()
    val database0 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    val feedEntry: OPDSAcquisitionFeedEntry = this.acquisitionFeedEntryWithAudioBook()
    val bookID = BookID.create("abcd")
    val databaseEntry = database0.createOrUpdate(bookID, OPDS12FeedConverter.convertEntry(this.accountID, feedEntry))

    for (index in 0..2) {
      val format = databaseEntry.findFormatHandle(BookDatabaseEntryFormatHandleAudioBook::class.java)
      Assertions.assertTrue(format != null, "Format is present")
      format!!

      val file = copyToTempFile("/org/nypl/simplified/tests/books/basic-manifest.json")
      format.copyInManifestAndURI(file.readBytes(), URI.create("urn:invalid"))
      format.deleteBookData(this.context())
    }

    val format = databaseEntry.findFormatHandle(BookDatabaseEntryFormatHandleAudioBook::class.java)
    format!!
  }

  /**
   * Creating a book database entry with an audio book format, and copying in a book and then
   * destroying the entry, works.
   *
   * @throws Exception On errors
   */

  @Test
  fun testEntryAudioBookCopyDestroyEntry() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())
    val directory = DirectoryUtilities.directoryCreateTemporary()
    val database0 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    val feedEntry: OPDSAcquisitionFeedEntry = this.acquisitionFeedEntryWithAudioBook()
    val bookID = BookID.create("abcd")
    val databaseEntry = database0.createOrUpdate(bookID, OPDS12FeedConverter.convertEntry(this.accountID, feedEntry))

    val format = databaseEntry.findFormatHandle(BookDatabaseEntryFormatHandleAudioBook::class.java)
    format!!
    val file = copyToTempFile("/org/nypl/simplified/tests/books/basic-manifest.json")
    format.copyInManifestAndURI(file.readBytes(), URI.create("urn:invalid"))

    databaseEntry.delete()
  }

  /**
   * Creating a book database entry with an epub format, and copying in a book and then
   * deleting the local book data repeatedly, works.
   *
   * @throws Exception On errors
   */

  @Test
  fun testEntryEPUBCopyDeleteRepeatedly() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())
    val directory = DirectoryUtilities.directoryCreateTemporary()
    val database0 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    val feedEntry: OPDSAcquisitionFeedEntry = this.acquisitionFeedEntryWithEPUB()
    val bookID = BookID.create("abcd")
    val databaseEntry = database0.createOrUpdate(bookID, OPDS12FeedConverter.convertEntry(this.accountID, feedEntry))

    for (index in 0..2) {
      val format = databaseEntry.findFormatHandle(BookDatabaseEntryFormatHandleEPUB::class.java)
      Assertions.assertTrue(format != null, "Format is present")
      format!!

      val file = copyToTempFile("/org/nypl/simplified/tests/books/empty.epub")
      format.copyInBook(file)
      format.deleteBookData(this.context())
    }

    val format = databaseEntry.findFormatHandle(BookDatabaseEntryFormatHandleEPUB::class.java)
    format!!
  }

  /**
   * Creating a book database entry with an epub format, and copying in a book and then
   * destroying the entry, works.
   *
   * @throws Exception On errors
   */

  @Test
  fun testEntryEPUBCopyDestroyEntry() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())
    val directory = DirectoryUtilities.directoryCreateTemporary()
    val database0 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    val feedEntry: OPDSAcquisitionFeedEntry = this.acquisitionFeedEntryWithEPUB()
    val bookID = BookID.create("abcd")
    val databaseEntry = database0.createOrUpdate(bookID, OPDS12FeedConverter.convertEntry(this.accountID, feedEntry))

    val format = databaseEntry.findFormatHandle(BookDatabaseEntryFormatHandleEPUB::class.java)
    format!!
    val file = copyToTempFile("/org/nypl/simplified/tests/books/empty.epub")
    format.copyInBook(file)

    databaseEntry.delete()
  }

  /**
   * Creating a book database entry with an pdf format, and copying in a book and then
   * deleting the local book data repeatedly, works.
   *
   * @throws Exception On errors
   */

  @Test
  fun testEntryPDFCopyDeleteRepeatedly() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())
    val directory = DirectoryUtilities.directoryCreateTemporary()
    val database0 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    val feedEntry: OPDSAcquisitionFeedEntry = this.acquisitionFeedEntryWithPDF()
    val bookID = BookID.create("abcd")
    val databaseEntry = database0.createOrUpdate(bookID, OPDS12FeedConverter.convertEntry(this.accountID, feedEntry))

    for (index in 0..2) {
      val format = databaseEntry.findFormatHandle(BookDatabaseEntryFormatHandlePDF::class.java)
      Assertions.assertTrue(format != null, "Format is present")
      format!!

      val file = copyToTempFile("/org/nypl/simplified/tests/books/empty.pdf")
      format.copyInBook(file)
      format.deleteBookData(this.context())
    }

    val format = databaseEntry.findFormatHandle(BookDatabaseEntryFormatHandlePDF::class.java)
    format!!
  }

  /**
   * Creating a book database entry with an pdf format, and copying in a book and then
   * destroying the entry, works.
   *
   * @throws Exception On errors
   */

  @Test
  fun testEntryPDFCopyDestroyEntry() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())
    val directory = DirectoryUtilities.directoryCreateTemporary()
    val database0 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    val feedEntry: OPDSAcquisitionFeedEntry = this.acquisitionFeedEntryWithPDF()
    val bookID = BookID.create("abcd")
    val databaseEntry = database0.createOrUpdate(bookID, OPDS12FeedConverter.convertEntry(this.accountID, feedEntry))

    val format = databaseEntry.findFormatHandle(BookDatabaseEntryFormatHandlePDF::class.java)
    format!!
    val file = copyToTempFile("/org/nypl/simplified/tests/books/empty.pdf")
    format.copyInBook(file)

    databaseEntry.delete()
  }

  /**
   * Creating a book database entry with an pdf format, and copying in a book and then
   * destroying the entry, works.
   *
   * @throws Exception On errors
   */

  @Test
  fun testEntryAudioBookSaveLoadClearPosition() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())
    val directory = DirectoryUtilities.directoryCreateTemporary()
    val database0 =
      BookDatabase.open(context = context(),
        parser = parser,
        serializer = serializer,
        formats = BookFormatsTesting.supportsEverything,
        owner = accountID,
        directory = directory,
        httpClient = this.httpClient
      )

    val feedEntry: OPDSAcquisitionFeedEntry = this.acquisitionFeedEntryWithAudioBook()
    val bookID = BookID.create("abcd")
    val databaseEntry = database0.createOrUpdate(bookID, OPDS12FeedConverter.convertEntry(this.accountID, feedEntry))

    val format = databaseEntry.findFormatHandle(BookDatabaseEntryFormatHandleAudioBook::class.java)
    format!!
    format.setLastReadLocation(
      SerializedBookmark20210828(
        opdsId = feedEntry.id,
        kind = BookmarkKind.BookmarkLastReadLocation,
        location = SerializedLocatorAudioBookTime1(
          audioBookId = "X",
          chapter = 1,
          part = 0,
          startOffsetMilliseconds = 1000L,
          timeMilliseconds = 230000L,
          duration = 500000L,
          title = "Title"
        ),
        deviceID = "",
        time = DateTime.now(),
        uri = null,
        bookChapterProgress = 0.5,
        bookChapterTitle = "Chapter",
        bookTitle = "Title",
        bookProgress = 0.25
      )
    )

    run {
      val book = databaseEntry.book
      val bookFormat = book.findFormat(BookFormatAudioBook::class.java)
      val lastReadLocation = bookFormat!!.lastReadLocation!!
      val location = lastReadLocation.location as SerializedLocatorAudioBookTime1
      Assertions.assertEquals("Title", location.title)
      Assertions.assertEquals(0, location.part)
      Assertions.assertEquals(1, location.chapter)
      Assertions.assertEquals(1000, location.startOffsetMilliseconds)
      Assertions.assertEquals(230000, location.timeMilliseconds)
    }

    format.setLastReadLocation(
      SerializedBookmark20210828(
        opdsId = feedEntry.id,
        kind = BookmarkKind.BookmarkLastReadLocation,
        location = SerializedLocatorAudioBookTime1(
          audioBookId = "X",
          chapter = 3,
          part = 2,
          title = "Title 2",
          timeMilliseconds = 46000L,
          startOffsetMilliseconds = 0L,
          duration = 80000L
        ),
        deviceID = "",
        time = DateTime.now(),
        uri = null,
        bookChapterProgress = 0.5,
        bookChapterTitle = "Chapter",
        bookTitle = "Title",
        bookProgress = 0.25
      )
    )
    run {
      val book = databaseEntry.book
      val bookFormat = book.findFormat(BookFormatAudioBook::class.java)
      val lastReadLocation = bookFormat!!.lastReadLocation!!
      val location = lastReadLocation.location as SerializedLocatorAudioBookTime1
      Assertions.assertEquals("Title 2", location.title)
      Assertions.assertEquals(2, location.part)
      Assertions.assertEquals(3, location.chapter)
      Assertions.assertEquals(0, location.startOffsetMilliseconds)
      Assertions.assertEquals(46000, location.timeMilliseconds)
    }

    format.setLastReadLocation(null)

    run {
      val book = databaseEntry.book
      val bookFormat = book.findFormat(BookFormatAudioBook::class.java)
      Assertions.assertEquals(null, bookFormat!!.lastReadLocation)
    }
  }

  /**
   * Opening a book database that has unsupported fulfilled books in it preserves the loans
   * but not the book data.
   */

  @Test
  fun testOpenWithUnsupportedFormats() {
    val parser = FeedEntryParser(OPDSJSONParser.newParser())
    val serializer = FeedEntrySerializer(OPDSJSONSerializer.newSerializer())
    val directory = DirectoryUtilities.directoryCreateTemporary()

    val bookID = BookID.create("abcd")

    /*
     * Create a book entry that claims to have fully downloaded an ACS-encrypted book.
     */

    run {
      val database =
        BookDatabase.open(context = context(),
          parser = parser,
          serializer = serializer,
          formats = BookFormatsTesting.supportsEverything,
          owner = accountID,
          directory = directory,
          httpClient = this.httpClient
        )
      val feedEntry: OPDSAcquisitionFeedEntry =
        this.acquisitionFeedEntryWithAdobeDRMEPUB()
      val entry0 =
        database.createOrUpdate(bookID, OPDS12FeedConverter.convertEntry(this.accountID, feedEntry))
      val formatHandle =
        entry0.findFormatHandle(BookDatabaseEntryFormatHandleEPUB::class.java)!!

      formatHandle.setDRMKind(BookDRMKind.ACS)
      val drmHandle = formatHandle.drmInformationHandle as BookDRMInformationHandleACS
      drmHandle.setACSMFile(File.createTempFile("file", ".acsm"))
      drmHandle.setAdobeRightsInformation(
        AdobeAdeptLoan(
          AdobeLoanID("loan"),
          ByteArray(23),
          false
        )
      )
      formatHandle.copyInBook(File.createTempFile("file", ".epub"))
      Assertions.assertEquals(true, formatHandle.format.isDownloaded)
    }

    /*
     * Check that when the book database is opened again, the book is still "downloaded"
     * and still ACS.
     */

    run {
      val database =
        BookDatabase.open(context = context(),
          parser = parser,
          serializer = serializer,
          formats = BookFormatsTesting.supportsEverything,
          owner = accountID,
          directory = directory,
          httpClient = this.httpClient
        )
      val entry0 =
        database.entry(bookID)
      val formatHandle =
        entry0.findFormatHandle(BookDatabaseEntryFormatHandleEPUB::class.java)!!

      Assertions.assertEquals(
        BookDRMInformationHandleACS::class.java,
        formatHandle.drmInformationHandle.javaClass
      )

      Assertions.assertEquals(true, formatHandle.format.isDownloaded)
    }

    /*
     * Check that when the book database is opened again but without support for ACS,
     * the book is no longer "downloaded".
     */

    run {
      val database =
        BookDatabase.open(context = context(),
          parser = parser,
          serializer = serializer,
          formats = BookFormatsTesting.supportsNothing,
          owner = accountID,
          directory = directory,
          httpClient = this.httpClient
        )
      val entry0 =
        database.entry(bookID)
      val formatHandle =
        entry0.findFormatHandle(BookDatabaseEntryFormatHandleEPUB::class.java)!!

      Assertions.assertEquals(
        BookDRMInformationHandleNone::class.java,
        formatHandle.drmInformationHandle.javaClass
      )
      Assertions.assertEquals(false, formatHandle.format.isDownloaded)
    }

    /*
     * If the book database is opened again with ACS support re-enabled, the book is no longer "downloaded"
     * and no longer ACS.
     */

    run {
      val database =
        BookDatabase.open(context = context(),
          parser = parser,
          serializer = serializer,
          formats = BookFormatsTesting.supportsEverything,
          owner = accountID,
          directory = directory,
          httpClient = this.httpClient
        )
      val entry0 =
        database.entry(bookID)
      val formatHandle =
        entry0.findFormatHandle(BookDatabaseEntryFormatHandleEPUB::class.java)!!

      Assertions.assertEquals(
        BookDRMInformationHandleNone::class.java,
        formatHandle.drmInformationHandle.javaClass
      )
      Assertions.assertEquals(false, formatHandle.format.isDownloaded)
    }
  }

  private fun compareBooks(book0: Book, book1: Book) {
    Assertions.assertEquals(book0.account, book1.account)
    Assertions.assertEquals(book0.cover, book1.cover)
    Assertions.assertEquals(book0.formats, book1.formats)
    Assertions.assertEquals(book0.id, book1.id)
    Assertions.assertEquals(book0.thumbnail, book1.thumbnail)
  }

  private fun <T : BookDatabaseEntryFormatHandle> checkOtherFormatsAreNotPresent(
    entry: BookDatabaseEntryType,
    clazz: Class<T>
  ) {
    val others =
      entry.formatHandles
        .filter { handle -> !clazz.isAssignableFrom(handle.javaClass) }

    this.logger.debug("other handles: {}", others)
    Assertions.assertEquals(0, others.size)
  }

  private fun acquisitionFeedEntryWithPDF(): OPDSAcquisitionFeedEntry {
    val revoke = null
    val eb = OPDSAcquisitionFeedEntry.newBuilder(
      "abcd",
      "Title",
      DateTime.now(),
      OPDSAvailabilityOpenAccess.get(revoke)
    )
    eb.addAcquisition(
      OPDSAcquisition(
        OPDSAcquisition.Relation.ACQUISITION_BORROW,
        Link.LinkBasic(URI.create("http://example.com")),
        mimeOf("application/pdf"),
        emptyList(),
        emptyMap()
      )
    )
    return eb.build()
  }

  private fun acquisitionFeedEntryWithAudioBook(): OPDSAcquisitionFeedEntry {
    val revoke = null
    val eb = OPDSAcquisitionFeedEntry.newBuilder(
      "abcd",
      "Title",
      DateTime.now(),
      OPDSAvailabilityOpenAccess.get(revoke)
    )
    eb.addAcquisition(
      OPDSAcquisition(
        OPDSAcquisition.Relation.ACQUISITION_BORROW,
        Link.LinkBasic(URI.create("http://example.com")),
        mimeOf("application/audiobook+json"),
        emptyList(),
        emptyMap()
      )
    )
    return eb.build()
  }

  private fun acquisitionFeedEntryWithAdobeDRMEPUB(): OPDSAcquisitionFeedEntry {
    val revoke = null
    val eb = OPDSAcquisitionFeedEntry.newBuilder(
      "abcd",
      "Title",
      DateTime.now(),
      OPDSAvailabilityOpenAccess.get(revoke)
    )

    eb.addAcquisition(
      OPDSAcquisition(
        OPDSAcquisition.Relation.ACQUISITION_BORROW,
        Link.LinkBasic(URI.create("http://example.com")),
        mimeOf("application/vnd.adobe.adept+xml"),
        listOf(
          OPDSIndirectAcquisition(
            mimeOf("application/epub+zip"),
            listOf(),
            emptyMap()
          )
        ),
        emptyMap()
      )
    )
    return eb.build()
  }

  private fun acquisitionFeedEntryWithEPUB(): OPDSAcquisitionFeedEntry {
    val revoke = null
    val eb = OPDSAcquisitionFeedEntry.newBuilder(
      "abcd",
      "Title",
      DateTime.now(),
      OPDSAvailabilityOpenAccess.get(revoke)
    )

    eb.addAcquisition(
      OPDSAcquisition(
        OPDSAcquisition.Relation.ACQUISITION_BORROW,
        Link.LinkBasic(URI.create("http://example.com")),
        mimeOf("application/epub+zip"),
        emptyList(),
        emptyMap()
      )
    )
    return eb.build()
  }

  @Throws(IOException::class)
  private fun copyToTempFile(
    name: String
  ): File {
    val file = File.createTempFile("simplified-book-database-", ".bin")
    logger.debug("copyToTempFile: {} -> {}", name, file)
    FileOutputStream(file).use { output ->
      BookDatabaseContract::class.java.getResourceAsStream(name)!!.use { input ->
        val buffer = ByteArray(4096)
        while (true) {
          val r = input.read(buffer)
          if (r == -1) {
            break
          }
          output.write(buffer, 0, r)
        }
        return file
      }
    }
  }

  private fun mimeOf(name: String): MIMEType {
    return MIMEParser.parseRaisingException(name)
  }
}
