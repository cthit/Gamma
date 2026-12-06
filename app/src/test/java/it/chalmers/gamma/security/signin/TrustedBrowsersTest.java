package it.chalmers.gamma.security.signin;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import jakarta.servlet.http.Cookie;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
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
  private final UserRepository users =
      (UserRepository)
          Proxy.newProxyInstance(
              UserRepository.class.getClassLoader(),
              new Class<?>[] {UserRepository.class},
              (proxy, method, args) -> {
                if (!method.getName().equals("sessionsRevokedAt")) {
                  throw new AssertionError(method.getName());
                }
                return Optional.ofNullable(this.revokedAt.get((UserId) args[0]));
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
        new Cookie(TrustedBrowsers.COOKIE, (NOW.toEpochMilli() + 1) + "." + parts[1]);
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
    browsers(NOW).trust(request(), response, this.user, NOW);
    String header = response.getHeader(HttpHeaders.SET_COOKIE);

    assertNotNull(header);
    assertTrue(header.contains("Path=/login"));
    assertTrue(header.contains("Secure"));
    assertTrue(header.contains("HttpOnly"));
    assertTrue(header.contains("SameSite=Lax"));
    assertFalse(header.contains(this.user.value().toString()));
  }

  private Cookie trust(TrustedBrowsers browsers, Cookie existing, UserId userId, Instant at) {
    MockHttpServletResponse response = new MockHttpServletResponse();
    browsers.trust(existing == null ? request() : request(existing), response, userId, at);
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
