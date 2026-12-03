package org.nypl.simplified.ui.accounts

import org.nypl.simplified.accounts.api.AccountProviderDescription
import java.net.URI

/**
 * A composition of the filters applied to the account registry list.
 *
 * Three filters are supported and are combined with a logical AND:
 *
 * 1. A search term: only libraries whose title contains the search term are shown.
 * 2. The managed device (MDM) allowlist: when a list of libraries has been set through
 *    the MDM configuration, only those libraries are shown.
 * 3. Existing accounts: libraries for which the patron already has an account are hidden.
 *
 * The default library always passes the MDM and existing-account filters: it is the
 * provider every patron is guaranteed to have accounts with, and must remain available
 * even when it is not in the MDM list or the patron already has it. The search filter
 * is always applied.
 *
 * When no filter is active, [predicate] returns `null`, meaning "accept everything".
 */

class AccountListRegistryFilter(
  private val searchTerm: String,
  private val mdmLibraryURIs: Set<URI>,
  private val accountProviderURIs: Set<URI>,
  private val defaultProviderURI: URI,
) {
  /**
   * @return A predicate that accepts a library description iff it passes every active
   * filter, or `null` if no filter is active
   */
  fun predicate(): ((AccountProviderDescription) -> Boolean)? {
    if (
      this.searchTerm.isBlank() &&
      this.mdmLibraryURIs.isEmpty() &&
      this.accountProviderURIs.isEmpty()
    ) {
      return null
    }

    return { description ->
      this.accepts(description)
    }
  }

  private fun accepts(description: AccountProviderDescription): Boolean {
    if (!this.searchMatch(description)) {
      return false
    }

    if (description.id == this.defaultProviderURI) {
      return true
    }

    return this.mdmMatch(description) && this.accountMatch(description)
  }

  private fun searchMatch(description: AccountProviderDescription): Boolean {
    val term = this.searchTerm.trim()
    if (term.isBlank()) {
      return true
    }

    return description.title.contains(term, ignoreCase = true)
  }

  private fun mdmMatch(description: AccountProviderDescription): Boolean {
    if (this.mdmLibraryURIs.isEmpty()) {
      return true
    }

    return this.mdmLibraryURIs.contains(description.id)
  }

  private fun accountMatch(description: AccountProviderDescription): Boolean {
    return !this.accountProviderURIs.contains(description.id)
  }
}
