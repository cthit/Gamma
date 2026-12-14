package it.chalmers.gamma.security.signin;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.user.domain.AccountStatus;
import it.chalmers.gamma.app.user.domain.SessionStart;
import it.chalmers.gamma.app.user.domain.SessionState;
import it.chalmers.gamma.app.user.domain.UserId;
import jakarta.servlet.http.Cookie;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class TrustedBrowsersTest {

  private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");

  private final UserId user = new UserId(UUID.randomUUID());
  private final UserId other = new UserId(UUID.randomUUID());
  private final Map<UserId, Instant> revokedAt = new HashMap<>();
  private final AccountStatus users =
      (AccountStatus)
          Proxy.newProxyInstance(
              AccountStatus.class.getClassLoader(),
              new Class<?>[] {AccountStatus.class},
              (proxy, method, args) -> {
                if (!method.getName().equals("sessions")) {
                  throw new AssertionError(method.getName());
                }
                return sessions((UserId) args[0]);
              });

  @Test
  void theBrowserIsTrustedOnlyForTheAccountThatConfirmed() {
    Cookie cookie = trust(browsers(NOW), null, this.user, NOW);

    assertTrue(browsers(NOW).isTrusted(request(cookie), this.user));
    assertFalse(browsers(NOW).isTrusted(request(cookie), this.other));
    assertFalse(browsers(NOW).isTrusted(request(), this.user));
  }

  @Test
  void trustEndsAfterThirtyDays() {
    Cookie cookie = trust(browsers(NOW), null, this.user, NOW);

    Instant later = NOW.plus(TrustedBrowsers.VALIDITY);
    assertTrue(browsers(later.minusSeconds(1)).isTrusted(request(cookie), this.user));
    assertFalse(browsers(later).isTrusted(request(cookie), this.user));
  }

  @Test
  void revokingTheSessionsAlsoEndsTrust() {
    Cookie cookie = trust(browsers(NOW), null, this.user, NOW);

    this.revokedAt.put(this.user, NOW.plusSeconds(1));
    assertFalse(browsers(NOW.plusSeconds(2)).isTrusted(request(cookie), this.user));

    Cookie again = trust(browsers(NOW.plusSeconds(3)), cookie, this.user, NOW.plusSeconds(3));
    assertTrue(browsers(NOW.plusSeconds(4)).isTrusted(request(again), this.user));
  }

  @Test
  void aChangedTimeOrSignatureIsNotTrusted() {
    Cookie cookie = trust(browsers(NOW), null, this.user, NOW);
    String[] parts = cookie.getValue().split("\\.");

    Cookie laterTime =
        new Cookie(
            TrustedBrowsers.COOKIE, (NOW.toEpochMilli() + 1) + "." + parts[1] + "." + parts[2]);
    assertFalse(browsers(NOW).isTrusted(request(laterTime), this.user));

    Cookie otherKey = trust(browsers(NOW, "another key"), null, this.user, NOW);
    assertFalse(browsers(NOW).isTrusted(request(otherKey), this.user));

    assertFalse(
        browsers(NOW).isTrusted(request(new Cookie(TrustedBrowsers.COOKIE, "garbage")), this.user));
  }

  @Test
  void severalAccountsCanBeRememberedInOneBrowser() {
    Cookie cookie = trust(browsers(NOW), null, this.user, NOW);
    cookie = trust(browsers(NOW), cookie, this.other, NOW.plusSeconds(1));

    assertTrue(browsers(NOW).isTrusted(request(cookie), this.user));
    assertTrue(browsers(NOW).isTrusted(request(cookie), this.other));

    for (int i = 0; i < TrustedBrowsers.MAX_ACCOUNTS; i++) {
      cookie = trust(browsers(NOW), cookie, new UserId(UUID.randomUUID()), NOW.plusSeconds(2 + i));
    }
    assertFalse(browsers(NOW).isTrusted(request(cookie), this.user));
  }

  @Test
  void confirmingAgainReplacesTheAccountsOlderConfirmation() {
    Cookie cookie = trust(browsers(NOW), null, this.user, NOW);
    cookie = trust(browsers(NOW), cookie, this.user, NOW.plusSeconds(1));

    assertEquals(1, cookie.getValue().split("~").length);
  }

  @Test
  void theCookieOnlyGoesToTheSignInPagesOverHttps() {
    MockHttpServletResponse response = new MockHttpServletResponse();
    browsers(NOW).trust(request(), response, new SessionStart(this.user, NOW, 0));
    String header = response.getHeader(HttpHeaders.SET_COOKIE);

    assertNotNull(header);
    assertTrue(header.contains("Path=/login"));
    assertTrue(header.contains("Secure"));
    assertTrue(header.contains("HttpOnly"));
    assertTrue(header.contains("SameSite=Lax"));
    assertFalse(header.contains(this.user.value().toString()));
  }

  private SessionState sessions(UserId id) {
    return new SessionState(revokedAt.containsKey(id) ? 1 : 0, revokedAt.get(id));
  }

  @Test
  void legacyCookiesRemainUsableUntilTheFirstRevocation() throws Exception {
    var mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec("key".getBytes(StandardCharsets.US_ASCII), "HmacSHA256"));
    var signature =
        mac.doFinal((user.value() + "|" + NOW.toEpochMilli()).getBytes(StandardCharsets.US_ASCII));
    var cookie =
        new Cookie(
            TrustedBrowsers.COOKIE,
            NOW.toEpochMilli()
                + "."
                + Base64.getUrlEncoder().withoutPadding().encodeToString(signature));
    assertTrue(browsers(NOW).isTrusted(request(cookie), user));
    revokedAt.put(user, NOW.minusSeconds(30));
    assertFalse(browsers(NOW).isTrusted(request(cookie), user));
  }

  @Test
  void skewedClocksCannotKeepTrustAcrossGenerations() {
    var old = trust(browsers(NOW), null, user, NOW.plusSeconds(10));
    revokedAt.put(user, NOW.minusSeconds(1));
    assertFalse(browsers(NOW).isTrusted(request(old), user));
    var forged = new Cookie(TrustedBrowsers.COOKIE, old.getValue().replace(".0.", ".1."));
    assertFalse(browsers(NOW).isTrusted(request(forged), user));
    var current = trust(browsers(NOW), old, user, NOW);
    assertTrue(browsers(NOW).isTrusted(request(current), user));
  }

  private Cookie trust(TrustedBrowsers browsers, Cookie existing, UserId userId, Instant at) {
    MockHttpServletResponse response = new MockHttpServletResponse();
    browsers.trust(
        existing == null ? request() : request(existing),
        response,
        new SessionStart(userId, at, sessions(userId).generation()));
    Cookie cookie = response.getCookie(TrustedBrowsers.COOKIE);
    assertNotNull(cookie);
    return cookie;
  }

  private TrustedBrowsers browsers(Instant now) {
    return browsers(now, "key");
  }

  private TrustedBrowsers browsers(Instant now, String key) {
    return new TrustedBrowsers(
        new SecretKeySpec(key.getBytes(), "HmacSHA256"),
        this.users,
        Clock.fixed(now, ZoneOffset.UTC));
  }

  private static MockHttpServletRequest request(Cookie... cookies) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    if (cookies.length > 0) {
      request.setCookies(cookies);
    }
    return request;
  }
}
