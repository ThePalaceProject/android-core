package org.nypl.simplified.tests.books.accounts

import android.app.Application
import android.content.Context
import com.fasterxml.jackson.databind.ObjectMapper
import io.reactivex.subjects.PublishSubject
import org.hamcrest.BaseMatcher
import org.hamcrest.Description
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.librarysimplified.http.api.LSHTTPClientConfiguration
import org.librarysimplified.http.api.LSHTTPClientType
import org.librarysimplified.http.api.LSHTTPNetworkAccess
import org.librarysimplified.http.vanilla.LSHTTPClients
import org.mockito.Mockito
import org.nypl.simplified.accounts.api.AccountAuthenticationCredentials
import org.nypl.simplified.accounts.api.AccountAuthenticationTokenInfo
import org.nypl.simplified.accounts.api.AccountDescription
import org.nypl.simplified.accounts.api.AccountEvent
import org.nypl.simplified.accounts.api.AccountID
import org.nypl.simplified.accounts.api.AccountLoginState
import org.nypl.simplified.accounts.api.AccountPassword
import org.nypl.simplified.accounts.api.AccountPreferences
import org.nypl.simplified.accounts.api.AccountProviderType
import org.nypl.simplified.accounts.api.AccountUsername
import org.nypl.simplified.accounts.database.AccountsDatabase
import org.nypl.simplified.accounts.database.api.AccountsDatabaseBooksException
import org.nypl.simplified.accounts.database.api.AccountsDatabaseDuplicateProviderException
import org.nypl.simplified.accounts.database.api.AccountsDatabaseException
import org.nypl.simplified.accounts.database.api.AccountsDatabaseOpenException
import org.nypl.simplified.accounts.json.AccountDescriptionJSON
import org.nypl.simplified.accounts.registry.api.AccountProviderRegistryType
import org.nypl.simplified.books.book_database.BookDatabases
import org.nypl.simplified.books.book_database.api.BookDatabaseException
import org.nypl.simplified.books.book_database.api.BookDatabaseFactoryType
import org.nypl.simplified.books.book_database.api.BookDatabaseType
import org.nypl.simplified.books.formats.api.BookFormatSupportType
import org.nypl.simplified.feeds.api.FeedEntryParserType
import org.nypl.simplified.feeds.api.FeedEntrySerializerType
import org.nypl.simplified.files.DirectoryUtilities
import org.nypl.simplified.files.FileUtilities
import org.nypl.simplified.patron.api.PatronAuthorization
import org.nypl.simplified.profiles.api.ProfileEvent
import org.nypl.simplified.tests.books.BookFormatsTesting
import org.nypl.simplified.tests.mocking.FakeAccountCredentialStorage
import org.nypl.simplified.tests.mocking.MockAccountProviders
import org.slf4j.LoggerFactory
import java.io.File
import java.io.IOException
import java.net.URI

abstract class AccountsDatabaseContract {

  private val logger = LoggerFactory.getLogger(AccountsDatabaseContract::class.java)

  private lateinit var accountEvents: PublishSubject<AccountEvent>
  private lateinit var accountProviders: AccountProviderRegistryType
  private lateinit var credentialStore: FakeAccountCredentialStorage
  private lateinit var profileEvents: PublishSubject<ProfileEvent>
  private lateinit var httpClient: LSHTTPClientType

  protected abstract fun context(): Application

  @BeforeEach
  open fun setup() {
    this.credentialStore = FakeAccountCredentialStorage()
    this.accountEvents = PublishSubject.create()
    this.profileEvents = PublishSubject.create()
    this.accountProviders = Mockito.mock(AccountProviderRegistryType::class.java)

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
   * An exception matcher that checks to see if the given accounts database exception has
   * at least one cause of the given type and with the given exception message.
   *
   * @param <T> The cause type
   */

  private class CausesContains<T : Exception>(
    private val exception_type: Class<T>,
    private val message: String
  ) : BaseMatcher<AccountsDatabaseException>() {

    private val logger = LoggerFactory.getLogger(CausesContains::class.java)

    override fun matches(item: Any): Boolean {
      if (item is AccountsDatabaseException) {
        for (c in item.causes()) {
          this.logger.debug("Cause: ", c)
          if (this.exception_type.isAssignableFrom(c.javaClass) && c.message!!.contains(this.message)) {
            return true
          }
        }
      }
      return false
    }

    override fun describeTo(description: Description) {
      description.appendText("must throw AccountsDatabaseException")
      description.appendText(" with at least one cause of type ${this.exception_type}")
      description.appendText(" with a message containing '${this.message}'")
    }
  }

  @Test
  @Throws(Exception::class)
  fun testOpenExistingNotDirectory() {
    val fileTemp = DirectoryUtilities.directoryCreateTemporary()
    val fileProfiles = File(fileTemp, "profiles")
    fileProfiles.mkdirs()
    val f_p = File(fileProfiles, "0")
    f_p.mkdirs()
    val f_acc = File(f_p, "accounts")
    val fAccGraveyard = File(f_p, "accounts-graveyard")

    FileUtilities.fileWriteUTF8(f_acc, "Hello!")

    val ex = Assertions.assertThrows(AccountsDatabaseException::class.java) {
      AccountsDatabase.open(
        context = this.context(),
        accountEvents = this.accountEvents,
        bookDatabases = this.bookDatabases(),
        bookFormatSupport = BookFormatsTesting.supportsEverything,
        accountCredentials = this.credentialStore,
        accountProviders = this.accountProviders,
        directory = f_acc,
        directoryGraveyard = fAccGraveyard,
        httpClient = this.httpClient
      )
    }

    val causes =
      ex.causes()
        .filterIsInstance<IOException>()
        .find { ex -> ex.message!!.contains("Not a directory") }
    Assertions.assertTrue(causes != null)
  }

  private fun bookDatabases(): BookDatabases {
    return BookDatabases
  }

  private fun onAccountResolutionStatus(
    accountProvider: URI,
    message: String
  ) {
    this.logger.debug("onAccountResolutionStatus: {}: {}", accountProvider, message)
  }

  /**
   * A bad subdirectory will be migrated but will still fail to open.
   */

  @Test
  @Throws(Exception::class)
  fun testOpenExistingBadSubdirectory() {
    val fileTemp = DirectoryUtilities.directoryCreateTemporary()
    val fileProfiles = File(fileTemp, "profiles")
    fileProfiles.mkdirs()
    val f_p = File(fileProfiles, "0")
    f_p.mkdirs()
    val f_acc = File(f_p, "accounts")
    f_acc.mkdirs()
    val fAccGraveyard = File(f_p, "accounts-graveyard")
    fAccGraveyard.mkdirs()
    val f_a = File(f_acc, "xyz")
    f_a.mkdirs()

    Assertions.assertEquals(0, fAccGraveyard.list()!!.size)

    val ex = Assertions.assertThrows(AccountsDatabaseException::class.java) {
      val database = AccountsDatabase.open(
        context = this.context(),
        accountEvents = this.accountEvents,
        bookDatabases = this.bookDatabases(),
        bookFormatSupport = BookFormatsTesting.supportsEverything,
        accountCredentials = this.credentialStore,
        accountProviders = this.accountProviders,
        directory = f_acc,
        directoryGraveyard = fAccGraveyard,
        httpClient = this.httpClient
      )
    }

    val causes =
      ex.causes()
        .filterIsInstance<IOException>()
        .find { ex -> ex.message!!.contains("Could not parse account: ") }
    Assertions.assertTrue(causes != null)

    Assertions.assertEquals(1, fAccGraveyard.list()!!.size)
  }

  @Test
  @Throws(Exception::class)
  fun testOpenExistingJSONMissing() {
    val fileTemp = DirectoryUtilities.directoryCreateTemporary()
    val fileProfiles = File(fileTemp, "profiles")
    fileProfiles.mkdirs()
    val f_p = File(fileProfiles, "0")
    f_p.mkdirs()
    val f_acc = File(f_p, "accounts")
    f_acc.mkdirs()
    val f_a = File(f_acc, "64e606e8-e242-4c5f-9bfb-63df11b187bd")
    f_a.mkdirs()
    val fAccGraveyard = File(f_p, "accounts-graveyard")

    val ex = Assertions.assertThrows(AccountsDatabaseException::class.java) {
      AccountsDatabase.open(
        context = this.context(),
        accountEvents = this.accountEvents,
        bookDatabases = this.bookDatabases(),
        bookFormatSupport = BookFormatsTesting.supportsEverything,
        accountCredentials = this.credentialStore,
        accountProviders = this.accountProviders,
        directory = f_acc,
        directoryGraveyard = fAccGraveyard,
        httpClient = this.httpClient
      )
    }

    val causes =
      ex.causes()
        .filterIsInstance<IOException>()
        .find { ex -> ex.message!!.contains("Could not parse account: ") }
    Assertions.assertTrue(causes != null)
  }

  @Test
  @Throws(Exception::class)
  fun testOpenExistingJSONUnparseable() {
    val fileTemp = DirectoryUtilities.directoryCreateTemporary()
    val fileProfiles = File(fileTemp, "profiles")
    fileProfiles.mkdirs()
    val f_p = File(fileProfiles, "0")
    f_p.mkdirs()
    val f_acc = File(f_p, "accounts")
    f_acc.mkdirs()
    val f_a = File(f_acc, "0")
    f_a.mkdirs()
    val fAccGraveyard = File(f_p, "accounts-graveyard")
    fAccGraveyard.mkdirs()

    val f_f = File(f_a, "account.json")
    FileUtilities.fileWriteUTF8(f_f, "} { this is not JSON { } { }")

    Assertions.assertEquals(0, fAccGraveyard.list()!!.size)

    val ex = Assertions.assertThrows(AccountsDatabaseException::class.java) {
      AccountsDatabase.open(
        context = this.context(),
        accountEvents = this.accountEvents,
        bookDatabases = this.bookDatabases(),
        bookFormatSupport = BookFormatsTesting.supportsEverything,
        accountCredentials = this.credentialStore,
        accountProviders = this.accountProviders,
        directory = f_acc,
        directoryGraveyard = fAccGraveyard,
        httpClient = this.httpClient
      )
    }

    val causes =
      ex.causes()
        .filterIsInstance<IOException>()
        .find { ex -> ex.message!!.contains("Could not parse account: ") }
    Assertions.assertTrue(causes != null)

    Assertions.assertEquals(1, fAccGraveyard.list()!!.size)
  }

  @Test
  @Throws(Exception::class)
  fun testOpenExistingEmpty() {
    val fileTemp = DirectoryUtilities.directoryCreateTemporary()
    val fileProfiles = File(fileTemp, "profiles")
    fileProfiles.mkdirs()
    val f_p = File(fileProfiles, "0")
    f_p.mkdirs()
    val f_acc = File(f_p, "accounts")
    val fAccGraveyard = File(f_p, "accounts-graveyard")

    val db = AccountsDatabase.open(
      context = this.context(),
      accountEvents = this.accountEvents,
      bookDatabases = this.bookDatabases(),
      bookFormatSupport = BookFormatsTesting.supportsEverything,
      accountCredentials = this.credentialStore,
      accountProviders = this.accountProviders,
      directory = f_acc,
      directoryGraveyard = fAccGraveyard,
      httpClient = this.httpClient
    )

    Assertions.assertEquals(0, db.accounts().size.toLong())
    Assertions.assertEquals(f_acc, db.directory())
  }

  @Test
  @Throws(Exception::class)
  fun testCreateAccount() {
    val fileTemp = DirectoryUtilities.directoryCreateTemporary()
    val fileProfiles = File(fileTemp, "profiles")
    fileProfiles.mkdirs()
    val f_p = File(fileProfiles, "0")
    f_p.mkdirs()
    val f_acc = File(f_p, "accounts")
    val fAccGraveyard = File(f_p, "accounts-graveyard")

    val accountProviders =
      MockAccountProviders.fakeAccountProviders()

    val db = AccountsDatabase.open(
      context = this.context(),
      accountEvents = this.accountEvents,
      bookDatabases = this.bookDatabases(),
      bookFormatSupport = BookFormatsTesting.supportsEverything,
      accountCredentials = this.credentialStore,
      accountProviders = this.accountProviders,
      directory = f_acc,
      directoryGraveyard = fAccGraveyard,
      httpClient = this.httpClient
    )

    val provider0 =
      MockAccountProviders.fakeProvider("http://www.example.com/accounts0/")
    val provider1 =
      MockAccountProviders.fakeProvider("http://www.example.com/accounts1/")

    val acc0 = db.createAccount(provider0)
    val acc1 = db.createAccount(provider1)

    Assertions.assertTrue(acc0.directory.isDirectory, "Account 0 directory exists")
    Assertions.assertTrue(acc1.directory.isDirectory, "Account 1 directory exists")
    Assertions.assertTrue(File(acc0.directory, "account.json").isFile, "Account 0 file exists")
    Assertions.assertTrue(File(acc1.directory, "account.json").isFile, "Account 1 file exists")

    Assertions.assertEquals(provider0, acc0.provider)
    Assertions.assertEquals(provider1, acc1.provider)

    Assertions.assertNotEquals(acc0.id, acc1.id)
    Assertions.assertNotEquals(acc0.directory, acc1.directory)

    Assertions.assertEquals(AccountLoginState.AccountNotLoggedIn(null), acc0.loginState)
    Assertions.assertEquals(AccountLoginState.AccountNotLoggedIn(null), acc1.loginState)
  }

  @Test
  @Throws(Exception::class)
  fun testCreateAccountProviderAlreadyUsed() {
    val fileTemp = DirectoryUtilities.directoryCreateTemporary()
    val fileProfiles = File(fileTemp, "profiles")
    fileProfiles.mkdirs()
    val f_p = File(fileProfiles, "0")
    f_p.mkdirs()
    val f_acc = File(f_p, "accounts")
    val fAccGraveyard = File(f_p, "accounts-graveyard")

    val db =
      AccountsDatabase.open(
        context = this.context(),
        accountEvents = this.accountEvents,
        bookDatabases = this.bookDatabases(),
        bookFormatSupport = BookFormatsTesting.supportsEverything,
        accountCredentials = this.credentialStore,
        accountProviders = this.accountProviders,
        directory = f_acc,
        directoryGraveyard = fAccGraveyard,
        httpClient = this.httpClient
      )

    val provider0 =
      MockAccountProviders.fakeProvider("http://www.example.com/accounts0/")

    val acc0 = db.createAccount(provider0)

    Assertions.assertThrows(AccountsDatabaseDuplicateProviderException::class.java) {
      val acc1 = db.createAccount(provider0)
    }
  }

  @Test
  @Throws(Exception::class)
  fun testCreateReopen() {
    val fileTemp = DirectoryUtilities.directoryCreateTemporary()
    val fileProfiles = File(fileTemp, "profiles")
    fileProfiles.mkdirs()
    val f_p = File(fileProfiles, "0")
    f_p.mkdirs()
    val f_acc = File(f_p, "accounts")
    val fAccGraveyard = File(f_p, "accounts-graveyard")

    val db0 = AccountsDatabase.open(
      context = this.context(),
      accountEvents = this.accountEvents,
      bookDatabases = this.bookDatabases(),
      bookFormatSupport = BookFormatsTesting.supportsEverything,
      accountCredentials = this.credentialStore,
      accountProviders = this.accountProviders,
      directory = f_acc,
      directoryGraveyard = fAccGraveyard,
      httpClient = this.httpClient
    )

    val provider0 =
      MockAccountProviders.fakeProvider("urn:fake:0")
    val provider1 =
      MockAccountProviders.fakeProvider("urn:fake:1")

    val acc0 = db0.createAccount(provider0)
    val acc1 = db0.createAccount(provider1)

    val db1 = AccountsDatabase.open(
      context = this.context(),
      accountEvents = this.accountEvents,
      bookDatabases = this.bookDatabases(),
      bookFormatSupport = BookFormatsTesting.supportsEverything,
      accountCredentials = this.credentialStore,
      accountProviders = this.accountProviders,
      directory = f_acc,
      directoryGraveyard = fAccGraveyard,
      httpClient = this.httpClient
    )

    val acr0 = db1.accounts()[acc0.id]!!
    val acr1 = db1.accounts()[acc1.id]!!

    Assertions.assertEquals(acc0.id, acr0.id)
    Assertions.assertEquals(acc1.id, acr1.id)
    Assertions.assertEquals(acc0.directory, acr0.directory)
    Assertions.assertEquals(acc1.directory, acr1.directory)
    Assertions.assertEquals(acc0.provider.id, acr0.provider.id)
    Assertions.assertEquals(acc1.provider.id, acr1.provider.id)
  }

  @Test
  @Throws(Exception::class)
  fun testSetCredentials() {
    val fileTemp = DirectoryUtilities.directoryCreateTemporary()
    val fileProfiles = File(fileTemp, "profiles")
    fileProfiles.mkdirs()
    val f_p = File(fileProfiles, "0")
    f_p.mkdirs()
    val f_acc = File(f_p, "accounts")
    val fAccGraveyard = File(f_p, "accounts-graveyard")

    val db0 = AccountsDatabase.open(
      context = this.context(),
      accountEvents = this.accountEvents,
      bookDatabases = this.bookDatabases(),
      bookFormatSupport = BookFormatsTesting.supportsEverything,
      accountCredentials = this.credentialStore,
      accountProviders = this.accountProviders,
      directory = f_acc,
      directoryGraveyard = fAccGraveyard,
      httpClient = this.httpClient
    )

    val provider0 =
      MockAccountProviders.fakeProvider("http://www.example.com/accounts0/")
    val acc0 = db0.createAccount(provider0)

    val creds =
      AccountAuthenticationCredentials.Basic(
        userName = AccountUsername("abcd"),
        password = AccountPassword("1234"),
        adobeCredentials = null,
        authenticationDescription = null,
        annotationsURI = URI("https://www.example.com"),
        deviceRegistrationURI = URI("https://www.example.com"),
        patronAuthorization = PatronAuthorization("identifier", null)
      )

    acc0.setLoginState(AccountLoginState.AccountLoggedIn(creds))
    Assertions.assertEquals(AccountLoginState.AccountLoggedIn(creds), acc0.loginState)

    acc0.updateCredentialsIfAvailable {
      when (it) {
        is AccountAuthenticationCredentials.Basic ->
          creds.copy(
            annotationsURI = URI.create("https://www.example.com/annotations"),
            deviceRegistrationURI = URI.create("https://www.example.com/deviceRegistration")
          )

        is AccountAuthenticationCredentials.BasicToken ->
          creds.copy(
            annotationsURI = URI.create("https://www.example.com/annotations"),
            deviceRegistrationURI = URI.create("https://www.example.com/deviceRegistration")
          )

        is AccountAuthenticationCredentials.SAML2_0 ->
          creds.copy(
            annotationsURI = URI.create("https://www.example.com/annotations"),
            deviceRegistrationURI = URI.create("https://www.example.com/deviceRegistration")
          )

        is AccountAuthenticationCredentials.OpenIDConnect ->
          creds.copy(
            annotationsURI = URI.create("https://www.example.com/annotations"),
            deviceRegistrationURI = URI.create("https://www.example.com/deviceRegistration")
          )
      }
    }

    Assertions.assertEquals(
      URI.create("https://www.example.com/annotations"),
      acc0.loginState.credentials?.annotationsURI
    )

    Assertions.assertEquals(
      URI.create("https://www.example.com/deviceRegistration"),
      acc0.loginState.credentials?.deviceRegistrationURI
    )
  }

  @Test
  @Throws(Exception::class)
  fun testUpdateBasicTokenCredentials() {
    val fileTemp = DirectoryUtilities.directoryCreateTemporary()
    val fileProfiles = File(fileTemp, "profiles")
    fileProfiles.mkdirs()
    val f_p = File(fileProfiles, "0")
    f_p.mkdirs()
    val f_acc = File(f_p, "accounts")
    val fAccGraveyard = File(f_p, "accounts-graveyard")

    val db0 = AccountsDatabase.open(
      context = this.context(),
      accountEvents = this.accountEvents,
      bookDatabases = this.bookDatabases(),
      bookFormatSupport = BookFormatsTesting.supportsEverything,
      accountCredentials = this.credentialStore,
      accountProviders = this.accountProviders,
      directory = f_acc,
      directoryGraveyard = fAccGraveyard,
      httpClient = this.httpClient
    )

    val provider0 =
      MockAccountProviders.fakeProvider("http://www.example.com/accounts0/")
    val acc0 = db0.createAccount(provider0)

    val creds =
      AccountAuthenticationCredentials.BasicToken(
        userName = AccountUsername("1234"),
        password = AccountPassword("5678"),
        authenticationTokenInfo = AccountAuthenticationTokenInfo(
          accessToken = "abcd",
          authURI = URI("https://www.authrefresh.com")
        ),
        adobeCredentials = null,
        authenticationDescription = null,
        annotationsURI = URI("https://www.example.com"),
        deviceRegistrationURI = URI("https://www.example.com"),
        patronAuthorization = PatronAuthorization("identifier", null)
      )

    acc0.setLoginState(AccountLoginState.AccountLoggedIn(creds))
    Assertions.assertEquals(AccountLoginState.AccountLoggedIn(creds), acc0.loginState)
    Assertions.assertEquals(
      (acc0.loginState.credentials as AccountAuthenticationCredentials.BasicToken).authenticationTokenInfo.accessToken,
      "abcd"
    )

    acc0.updateBasicTokenCredentials("efgh")
    Assertions.assertEquals(
      (acc0.loginState.credentials as AccountAuthenticationCredentials.BasicToken).authenticationTokenInfo.accessToken,
      "efgh"
    )

    acc0.updateBasicTokenCredentials(null)
    Assertions.assertEquals(
      (acc0.loginState.credentials as AccountAuthenticationCredentials.BasicToken).authenticationTokenInfo.accessToken,
      "efgh"
    )
  }

  @Test
  @Throws(Exception::class)
  fun testSetProviderWrongID() {
    val fileTemp = DirectoryUtilities.directoryCreateTemporary()
    val fileProfiles = File(fileTemp, "profiles")
    fileProfiles.mkdirs()
    val f_p = File(fileProfiles, "0")
    f_p.mkdirs()
    val f_acc = File(f_p, "accounts")
    val fAccGraveyard = File(f_p, "accounts-graveyard")

    val db0 = AccountsDatabase.open(
      context = this.context(),
      accountEvents = this.accountEvents,
      bookDatabases = this.bookDatabases(),
      bookFormatSupport = BookFormatsTesting.supportsEverything,
      accountCredentials = this.credentialStore,
      accountProviders = this.accountProviders,
      directory = f_acc,
      directoryGraveyard = fAccGraveyard,
      httpClient = this.httpClient
    )

    val provider0 =
      MockAccountProviders.fakeProvider("http://www.example.com/accounts0/")
    val provider1 =
      MockAccountProviders.fakeProvider("http://www.example.com/accounts1/")

    val acc0 = db0.createAccount(provider0)

    Assertions.assertThrows(AccountsDatabaseException::class.java) {
      acc0.setAccountProvider(provider1)
    }
  }

  @Test
  @Throws(Exception::class)
  fun testSetProviderOK() {
    val fileTemp = DirectoryUtilities.directoryCreateTemporary()
    val fileProfiles = File(fileTemp, "profiles")
    fileProfiles.mkdirs()
    val f_p = File(fileProfiles, "0")
    f_p.mkdirs()
    val f_acc = File(f_p, "accounts")
    val fAccGraveyard = File(f_p, "accounts-graveyard")

    val db0 = AccountsDatabase.open(
      context = this.context(),
      accountEvents = this.accountEvents,
      bookDatabases = this.bookDatabases(),
      bookFormatSupport = BookFormatsTesting.supportsEverything,
      accountCredentials = this.credentialStore,
      accountProviders = this.accountProviders,
      directory = f_acc,
      directoryGraveyard = fAccGraveyard,
      httpClient = this.httpClient
    )

    val provider0 =
      MockAccountProviders.fakeProvider("http://www.example.com/accounts0/")
    val provider1 =
      MockAccountProviders.fakeProvider("http://www.example.com/accounts0/")

    val acc0 = db0.createAccount(provider0)
    acc0.setAccountProvider(provider1)
  }

  @Test
  @Throws(Exception::class)
  fun testCreateAccountFailureLeavesNoOrphanDirectory() {
    val fileTemp = DirectoryUtilities.directoryCreateTemporary()
    val fileProfiles = File(fileTemp, "profiles")
    fileProfiles.mkdirs()
    val f_p = File(fileProfiles, "0")
    f_p.mkdirs()
    val f_acc = File(f_p, "accounts")
    val fAccGraveyard = File(f_p, "accounts-graveyard")

    val db = AccountsDatabase.open(
      context = this.context(),
      accountEvents = this.accountEvents,
      bookDatabases = this.failingBookDatabaseFactory(),
      bookFormatSupport = BookFormatsTesting.supportsEverything,
      accountCredentials = this.credentialStore,
      accountProviders = this.accountProviders,
      directory = f_acc,
      directoryGraveyard = fAccGraveyard,
      httpClient = this.httpClient
    )

    val provider0 =
      MockAccountProviders.fakeProvider("http://www.example.com/accounts0/")

    Assertions.assertThrows(AccountsDatabaseBooksException::class.java) {
      db.createAccount(provider0)
    }

    Assertions.assertEquals(0, db.accounts().size.toLong())

    /*
     * No partially-created directory is left behind.
     */

    val entries = f_acc.list()
    Assertions.assertTrue(
      entries == null || entries.isEmpty(),
      "failed account left leftover directory entries: $entries",
    )

    /*
     * A subsequent open succeeds and reports zero accounts; no orphan directory poisons
     * the open.
     */

    val db1 = AccountsDatabase.open(
      context = this.context(),
      accountEvents = this.accountEvents,
      bookDatabases = this.bookDatabases(),
      bookFormatSupport = BookFormatsTesting.supportsEverything,
      accountCredentials = this.credentialStore,
      accountProviders = this.accountProviders,
      directory = f_acc,
      directoryGraveyard = fAccGraveyard,
      httpClient = this.httpClient
    )

    Assertions.assertEquals(0, db1.accounts().size.toLong())
    Assertions.assertFalse(fAccGraveyard.exists())
  }

  @Test
  @Throws(Exception::class)
  fun testOpenWithFailedGraveyardMove() {
    val fileTemp = DirectoryUtilities.directoryCreateTemporary()
    val fileProfiles = File(fileTemp, "profiles")
    fileProfiles.mkdirs()
    val f_p = File(fileProfiles, "0")
    f_p.mkdirs()
    val f_acc = File(f_p, "accounts")
    f_acc.mkdirs()
    val fAccGraveyard = File(f_p, "accounts-graveyard")

    /*
     * Create an invalid account directory (a valid UUID name with no account.json).
     */

    val f_a = File(f_acc, "64e606e8-e242-4c5f-9bfb-63df11b187bd")
    f_a.mkdirs()

    /*
     * Pre-create a non-empty directory at the graveyard destination so that the
     * file rename fails.
     */

    val f_target = File(fAccGraveyard, "64e606e8-e242-4c5f-9bfb-63df11b187bd")
    f_target.mkdirs()
    FileUtilities.fileWriteUTF8(File(f_target, "sentinel"), "do not remove")

    /*
     * The open must fail with a database exception and not a raw I/O exception.
     */

    val ex = Assertions.assertThrows(AccountsDatabaseOpenException::class.java) {
      AccountsDatabase.open(
        context = this.context(),
        accountEvents = this.accountEvents,
        bookDatabases = this.bookDatabases(),
        bookFormatSupport = BookFormatsTesting.supportsEverything,
        accountCredentials = this.credentialStore,
        accountProviders = this.accountProviders,
        directory = f_acc,
        directoryGraveyard = fAccGraveyard,
        httpClient = this.httpClient
      )
    }

    val messages = ex.causes().mapNotNull { cause -> cause.message }
    Assertions.assertTrue(
      messages.any { message -> message.contains("Could not parse account: ") },
      "missing parse cause: " + messages,
    )
    Assertions.assertTrue(
      messages.any { message -> message.contains("Could not move account to graveyard: ") },
      "missing move cause: " + messages,
    )

    Assertions.assertTrue(f_a.isDirectory, "account directory remains after a failed move")
    Assertions.assertTrue(File(f_target, "sentinel").exists(), "graveyard target not clobbered")
  }

  @Test
  @Throws(Exception::class)
  fun testOpenWithDuplicateProviderAndFailedGraveyardMove() {
    val fileTemp = DirectoryUtilities.directoryCreateTemporary()
    val fileProfiles = File(fileTemp, "profiles")
    fileProfiles.mkdirs()
    val f_p = File(fileProfiles, "0")
    f_p.mkdirs()
    val f_acc = File(f_p, "accounts")
    f_acc.mkdirs()
    val fAccGraveyard = File(f_p, "accounts-graveyard")

    val provider0 =
      MockAccountProviders.fakeProvider("http://www.example.com/accounts0/")

    /*
     * Craft two valid account directories that both claim the same provider.
     */

    val f_a0 = File(f_acc, "aaaaaaaa-0000-4000-8000-000000000000")
    this.createAccountDirectory(f_a0, provider0)

    val f_a1 = File(f_acc, "bbbbbbbb-0000-4000-8000-000000000000")
    this.createAccountDirectory(f_a1, provider0)

    /*
     * Pre-create non-empty directories at the graveyard destinations so that the
     * file rename fails.
     */

    val f_target0 = File(fAccGraveyard, "aaaaaaaa-0000-4000-8000-000000000000")
    f_target0.mkdirs()
    FileUtilities.fileWriteUTF8(File(f_target0, "sentinel"), "do not remove")

    val f_target1 = File(fAccGraveyard, "bbbbbbbb-0000-4000-8000-000000000000")
    f_target1.mkdirs()
    FileUtilities.fileWriteUTF8(File(f_target1, "sentinel"), "do not remove")

    /*
     * The open succeeds: the duplicate is skipped, the failed graveyard move does not
     * escape, and both accounts remain on disk.
     */

    val db1 = AccountsDatabase.open(
      context = this.context(),
      accountEvents = this.accountEvents,
      bookDatabases = this.bookDatabases(),
      bookFormatSupport = BookFormatsTesting.supportsEverything,
      accountCredentials = this.credentialStore,
      accountProviders = this.accountProviders,
      directory = f_acc,
      directoryGraveyard = fAccGraveyard,
      httpClient = this.httpClient
    )

    Assertions.assertEquals(1, db1.accounts().size.toLong())

    val keptAccount = db1.accounts().values.first()
    Assertions.assertEquals(provider0.id, keptAccount.provider.id)

    Assertions.assertEquals(2, f_acc.list()!!.size.toLong())
    Assertions.assertTrue(File(f_target0, "sentinel").exists(), "graveyard target 0 not clobbered")
    Assertions.assertTrue(File(f_target1, "sentinel").exists(), "graveyard target 1 not clobbered")
  }

  /**
   * A [BookDatabaseFactoryType] that always fails to open a database. Unlike a pure stub,
   * it creates the books directory first, mirroring the real implementation.
   */

  private fun failingBookDatabaseFactory(): BookDatabaseFactoryType {
    return object : BookDatabaseFactoryType {
      override fun openDatabase(
        context: Application,
        parser: FeedEntryParserType,
        serializer: FeedEntrySerializerType,
        httpClient: LSHTTPClientType,
        formats: BookFormatSupportType,
        owner: AccountID,
        directory: File,
      ): BookDatabaseType {
        directory.mkdirs()
        throw BookDatabaseException(
          "simulated book database failure",
          listOf(IOException("simulated book database failure")),
        )
      }

      override fun openDatabase(
        context: Application,
        formats: BookFormatSupportType,
        httpClient: LSHTTPClientType,
        owner: AccountID,
        directory: File,
      ): BookDatabaseType {
        directory.mkdirs()
        throw BookDatabaseException(
          "simulated book database failure",
          listOf(IOException("simulated book database failure")),
        )
      }
    }
  }

  /**
   * Create an account directory that is indistinguishable from a real one (books
   * directory and a valid account.json containing the given provider).
   */

  private fun createAccountDirectory(directory: File, provider: AccountProviderType) {
    directory.mkdirs()
    File(directory, "books").mkdirs()

    val preferences =
      AccountPreferences(
        bookmarkSyncingPermitted = true,
        catalogURIOverride = null,
        announcementsAcknowledged = listOf(),
      )
    val description =
      AccountDescription
        .builder(provider, preferences)
        .build()

    FileUtilities.fileWriteUTF8(
      File(directory, "account.json"),
      AccountDescriptionJSON.serializeToString(ObjectMapper(), description),
    )
  }
}
