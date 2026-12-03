package org.nypl.simplified.tests.ui

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.nypl.simplified.accounts.api.AccountProviderDescription
import org.nypl.simplified.ui.accounts.AccountListRegistryFilter
import java.net.URI
import java.time.OffsetDateTime

class AccountListRegistryFilterTest {

  private val libraryA =
    URI.create("urn:uuid:00000000-0000-4000-8000-000000000000")
  private val libraryB =
    URI.create("urn:uuid:00000000-0000-4000-8000-000000000001")
  private val libraryC =
    URI.create("urn:uuid:00000000-0000-4000-8000-000000000002")
  private val defaultProvider =
    URI.create("urn:uuid:00000000-0000-4000-8000-000000000099")

  private fun description(
    id: URI,
    title: String,
  ): AccountProviderDescription {
    return AccountProviderDescription(
      id = id,
      title = title,
      description = null,
      updated = OffsetDateTime.now(),
      links = listOf(),
      images = listOf(),
    )
  }

  private fun predicateFor(
    defaultProviderURI: URI,
    searchTerm: String = "",
    mdmLibraryURIs: Set<URI> = emptySet(),
    accountProviderURIs: Set<URI> = emptySet(),
  ): (AccountProviderDescription) -> Boolean {
    val filter =
      AccountListRegistryFilter(
        searchTerm = searchTerm,
        mdmLibraryURIs = mdmLibraryURIs,
        accountProviderURIs = accountProviderURIs,
        defaultProviderURI = defaultProviderURI,
      )
    val predicate = filter.predicate()
    if (predicate == null) {
      throw AssertionError("Expected a non-null predicate")
    }
    return predicate
  }

  @Test
  fun noFiltersAcceptsEverything() {
    val filter =
      AccountListRegistryFilter(
        searchTerm = "",
        mdmLibraryURIs = emptySet(),
        accountProviderURIs = emptySet(),
        defaultProviderURI = this.defaultProvider,
      )

    assertNull(filter.predicate())
  }

  @Test
  fun searchMatchesTitleCaseInsensitively() {
    val predicate =
      this.predicateFor(defaultProviderURI = this.defaultProvider, searchTerm = "alpha")

    val match =
      description(this.libraryA, "Alpha Library")
    val nonMatch =
      description(this.libraryB, "Beta Library")

    assertTrue(predicate.invoke(match))
    assertFalse(predicate.invoke(nonMatch))
  }

  @Test
  fun mdmAllowlistRestrictsToConfiguredLibraries() {
    val predicate =
      this.predicateFor(
        defaultProviderURI = this.defaultProvider,
        mdmLibraryURIs = setOf(this.libraryA, this.libraryB),
      )

    val allowed =
      description(this.libraryA, "Alpha Library")
    val notAllowed =
      description(this.libraryC, "Gamma Library")

    assertTrue(predicate.invoke(allowed))
    assertFalse(predicate.invoke(notAllowed))
  }

  @Test
  fun existingAccountsExcludesConfiguredProviders() {
    val predicate =
      this.predicateFor(defaultProviderURI = this.defaultProvider, accountProviderURIs = setOf(this.libraryA))

    val existing =
      description(this.libraryA, "Alpha Library")
    val newLibrary =
      description(this.libraryB, "Beta Library")

    assertFalse(predicate.invoke(existing))
    assertTrue(predicate.invoke(newLibrary))
  }

  @Test
  fun allFiltersMustPass() {
    val predicate =
      this.predicateFor(
        defaultProviderURI = this.defaultProvider,
        searchTerm = "alpha",
        mdmLibraryURIs = setOf(this.libraryA, this.libraryB),
        accountProviderURIs = setOf(this.libraryB),
      )

    // Passes all three filters.
    val passing =
      description(this.libraryA, "Alpha Library")

    // Fails the search term.
    val searchFail =
      description(this.libraryA, "Search Failure")

    // Fails the MDM allowlist.
    val mdmFail =
      description(this.libraryC, "Alpha Library")

    // Fails the existing-accounts exclusion.
    val accountFail =
      description(this.libraryB, "Alpha Library")

    assertTrue(predicate.invoke(passing))
    assertFalse(predicate.invoke(searchFail))
    assertFalse(predicate.invoke(mdmFail))
    assertFalse(predicate.invoke(accountFail))
  }

  @Test
  fun defaultProviderBypassesMmdAndAccountsFilters() {
    val predicate =
      this.predicateFor(
        defaultProviderURI = this.defaultProvider,
        mdmLibraryURIs = setOf(this.libraryA),
        accountProviderURIs = setOf(this.defaultProvider, this.libraryA),
      )

    // The default provider is not in the MDM list and has an account; it must still show.
    val defaultDescription =
      description(this.defaultProvider, "Default Library")

    assertTrue(predicate.invoke(defaultDescription))

    // A non-default library that fails either filter is still hidden.
    val existing =
      description(this.libraryA, "Alpha Library")
    assertFalse(predicate.invoke(existing))
  }

  @Test
  fun defaultProviderDoesNotBypassSearch() {
    val predicate =
      this.predicateFor(defaultProviderURI = this.defaultProvider, searchTerm = "alpha")

    val matching =
      description(this.defaultProvider, "Alpha Library")
    val nonMatching =
      description(this.defaultProvider, "Default Library")

    assertTrue(predicate.invoke(matching))
    assertFalse(predicate.invoke(nonMatching))
  }
}
