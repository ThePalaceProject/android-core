package org.nypl.simplified.accounts.api

import android.content.Intent
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.URLDecoder
import java.util.UUID
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Functions and values for OIDC.
 */

object AccountOIDC {
  private val logger =
    LoggerFactory.getLogger(AccountOIDC::class.java)

  /**
   * The OIDC callback URI scheme.
   */

  val oidcCallbackScheme =
    "palace-oidc-callback"

  /**
   * The OIDC callback host.
   */

  val oidcCallbackHost =
    "org.thepalaceproject.oidc"

  /**
   * The OIDC login callback URI for a given account.
   */

  fun oidcCallbackLoginURI(account: AccountID): URI =
    URI.create("${this.oidcCallbackScheme}://${this.oidcCallbackHost}/login/${account.uuid}/")

  /**
   * The OIDC logout callback URI for a given account.
   */

  fun oidcCallbackLogoutURI(account: AccountID): URI =
    URI.create("${this.oidcCallbackScheme}://${this.oidcCallbackHost}/logout/${account.uuid}/")

  /**
   * Check if an intent is an OIDC callback intent.
   */

  fun isIntentOIDC(intent: Intent): Boolean {
    val data = intent.data
    if (data == null) {
      this.logger.warn("Received an intent with no data. Ignoring it!")
      return false
    }
    this.logger.debug("Received an intent with data: {}", data)
    if (data.scheme != this.oidcCallbackScheme) {
      this.logger.warn("Received an intent with scheme ${data.scheme}. Ignoring it!")
      return false
    }
    if (data.host != this.oidcCallbackHost) {
      this.logger.warn("Received an intent with host ${data.host}. Ignoring it!")
      return false
    }
    return true
  }

  private val loginPattern =
    Pattern.compile("^/login/([0-9a-f]{8}-[0-9a-f]{4}-[0-5][0-9a-f]{3}-[089ab][0-9a-f]{3}-[0-9a-f]{12})/$")

  private val logoutPattern =
    Pattern.compile("^/logout/([0-9a-f]{8}-[0-9a-f]{4}-[0-5][0-9a-f]{3}-[089ab][0-9a-f]{3}-[0-9a-f]{12})/$")

  fun parseOIDCCallback(data: URI): AccountOIDCParsedCallback {
    val path = data.path
    val matcherLogin = loginPattern.matcher(path)
    if (matcherLogin.matches()) {
      return parseOIDCCallbackLogin(data, matcherLogin)
    }

    val matcherLogout = logoutPattern.matcher(path)
    if (matcherLogout.matches()) {
      return parseOIDCCallbackLogout(matcherLogout)
    }

    throw IllegalArgumentException("Unparseable intent data: $data")
  }

  private fun parseOIDCCallbackLogout(matcher: Matcher): AccountOIDCParsedCallback {
    val accountIDText =
      matcher.group(1)
    val accountID =
      AccountID(UUID.fromString(accountIDText))

    return AccountOIDCParsedCallbackLogout(
      account = accountID,
    )
  }

  private fun parseOIDCCallbackLogin(
    data: URI,
    matcher: Matcher,
  ): AccountOIDCParsedCallback {
    val accountIDText =
      matcher.group(1)
    val accountID =
      AccountID(UUID.fromString(accountIDText))

    /*
     * Use the raw query (still percent-encoded) so that the '&' and '=' splitting
     * below is not corrupted by encoded characters in the token. The raw value is
     * percent-decoded exactly once, here, after the split.
     */
    val queryRaw = data.rawQuery
    if (queryRaw == null) {
      throw IllegalArgumentException("Missing query parameters: $data")
    }
    val queryParameters =
      queryRaw.split('&')

    var accessToken: String? = null
    for (parameter in queryParameters) {
      // Empty segments are separator artifacts (trailing '&', doubled '&&'), not parameters.
      if (parameter.isEmpty()) {
        continue
      }
      val keyValue = parameter.split('=', limit = 2)
      if (keyValue.size < 2) {
        throw IllegalArgumentException("Malformed query parameter in OIDC callback: '$parameter'")
      }
      val key = keyValue[0]
      val value = URLDecoder.decode(keyValue[1], "UTF-8").trim()

      if (key == "access_token") {
        accessToken = value
      }
    }

    if (accessToken == null || accessToken.isEmpty()) {
      throw IllegalArgumentException("Failed to locate an access_token parameter: $data")
    }

    return AccountOIDCParsedCallbackLogin(
      account = accountID,
      accessToken = accessToken,
    )
  }

  sealed interface AccountOIDCParsedCallback {
    val account: AccountID
  }

  data class AccountOIDCParsedCallbackLogin(
    override val account: AccountID,
    val accessToken: String,
  ) : AccountOIDCParsedCallback

  data class AccountOIDCParsedCallbackLogout(
    override val account: AccountID,
  ) : AccountOIDCParsedCallback
}
