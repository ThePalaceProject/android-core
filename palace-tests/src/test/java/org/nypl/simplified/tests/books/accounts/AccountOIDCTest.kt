package org.nypl.simplified.tests.books.accounts

import com.nimbusds.jwt.JWTParser
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.nypl.simplified.accounts.api.AccountOIDC
import java.net.URI
import java.nio.charset.StandardCharsets

class AccountOIDCTest {

  @Test
  fun testParseLogin0() {
    val text = URI.create(resourceTextOf("login-callback0.txt"))
    val parsed = AccountOIDC.parseOIDCCallback(text) as AccountOIDC.AccountOIDCParsedCallbackLogin
    assertEquals("8864fa60-6e5f-40f5-beb4-42f21c1fb139", parsed.account.uuid.toString())
    JWTParser.parse(parsed.accessToken)
  }

  @Test
  fun testParseLogout0() {
    val text = URI.create(resourceTextOf("logout-callback0.txt"))
    val parsed = AccountOIDC.parseOIDCCallback(text) as AccountOIDC.AccountOIDCParsedCallbackLogout
    assertEquals("8864fa60-6e5f-40f5-beb4-42f21c1fb139", parsed.account.uuid.toString())
  }

  @Test
  fun testParseLoginTokenWithEqualsSign() {
    // Regression for: split('=') without a limit truncated the token at the first '='.
    val accessToken = this.tokenOfQuery("access_token=a%3Db%3D%3D")
    assertEquals("a=b==", accessToken)
  }

  @Test
  fun testParseLoginTokenWithAmpersand() {
    // Regression for: splitting the percent-decoded query on '&' corrupted the token.
    val accessToken = this.tokenOfQuery("access_token=a%26b%26c")
    assertEquals("a&b&c", accessToken)
  }

  @Test
  fun testParseLoginTokenWithPercentSign() {
    // A literal '%' in the token must survive exactly one percent-decode.
    val accessToken = this.tokenOfQuery("access_token=a%25b%25c")
    assertEquals("a%b%c", accessToken)
  }

  @Test
  fun testParseLoginTokenMixedEncodedCharacters() {
    // Combines '=', '&', '/', and '+' in a single token.
    val accessToken = this.tokenOfQuery("access_token=a%3Db%26c%3Dd%2Fe%2Ff%2Bg")
    assertEquals("a=b&c=d/e/f+g", accessToken)
  }

  @Test
  fun testParseLoginTokenEncodedSpaceAndPlus() {
    // Both forms decode to a space, matching the SAML flow's decoding.
    val accessToken = this.tokenOfQuery("access_token=a%20b+c")
    assertEquals("a b c", accessToken)
  }

  @Test
  fun testParseLoginTokenWhitespaceTrimmed() {
    val accessToken = this.tokenOfQuery("access_token=%20abc%20")
    assertEquals("abc", accessToken)
  }

  @Test
  fun testParseLoginDuplicateAccessTokenLastWins() {
    // Duplicate access_token parameters: the last one wins.
    val accessToken = this.tokenOfQuery("access_token=one&access_token=two")
    assertEquals("two", accessToken)
  }

  @Test
  fun testParseLoginExtraParametersIgnored() {
    val accessToken = this.tokenOfQuery("excess_torque=abcd&access_token=token&patron_info=%7B%7D")
    assertEquals("token", accessToken)
  }

  @Test
  fun testParseLoginTrailingSeparatorIgnored() {
    val accessToken = this.tokenOfQuery("access_token=token&")
    assertEquals("token", accessToken)
  }

  @Test
  fun testParseLoginError0() {
    val text = URI.create("palace-oidc-callback://org.thepalaceproject.oidc/login/x/?access_token=x")

    Assertions.assertThrows(IllegalArgumentException::class.java) {
      AccountOIDC.parseOIDCCallback(text)
    }
  }

  @Test
  fun testParseLoginError1() {
    val text = URI.create("palace-oidc-callback://org.thepalaceproject.oidc/login/980b1d61-5617-4f36-bb27-4acee5b44ca5/")

    Assertions.assertThrows(IllegalArgumentException::class.java) {
      AccountOIDC.parseOIDCCallback(text)
    }
  }

  @Test
  fun testParseLoginError2() {
    val text = URI.create("palace-oidc-callback://org.thepalaceproject.oidc/login/980b1d61-5617-4f36-bb27-4acee5b44ca5/?excess_torque=abcd")

    Assertions.assertThrows(IllegalArgumentException::class.java) {
      AccountOIDC.parseOIDCCallback(text)
    }
  }

  @Test
  fun testParseLoginErrorMalformedParameter() {
    // A parameter with no '=' is a malformed callback, not an in-range exception.
    val text = this.encodedLoginText("foo&access_token=bar")

    Assertions.assertThrows(IllegalArgumentException::class.java) {
      AccountOIDC.parseOIDCCallback(text)
    }
  }

  @Test
  fun testParseLoginErrorEmptyAccessToken() {
    val text = this.encodedLoginText("access_token=")

    Assertions.assertThrows(IllegalArgumentException::class.java) {
      AccountOIDC.parseOIDCCallback(text)
    }
  }

  @Test
  fun testParseLoginErrorEmptyQuery() {
    val text = this.encodedLoginText("")

    Assertions.assertThrows(IllegalArgumentException::class.java) {
      AccountOIDC.parseOIDCCallback(text)
    }
  }

  private fun tokenOfQuery(query: String): String {
    val parsed =
      AccountOIDC.parseOIDCCallback(this.encodedLoginText(query)) as AccountOIDC.AccountOIDCParsedCallbackLogin
    return parsed.accessToken
  }

  private fun encodedLoginText(query: String): URI {
    val text =
      "palace-oidc-callback://org.thepalaceproject.oidc/login/8864fa60-6e5f-40f5-beb4-42f21c1fb139/?$query"
    return URI.create(text)
  }

  private fun resourceTextOf(
    name: String
  ): String {
    val path =
      "/org/nypl/simplified/tests/books/accounts/oidc/${name}"
    val stream =
      AccountOIDCTest::class.java.getResourceAsStream(path)!!
    return String(stream.readBytes(), StandardCharsets.UTF_8).trim()
  }
}
