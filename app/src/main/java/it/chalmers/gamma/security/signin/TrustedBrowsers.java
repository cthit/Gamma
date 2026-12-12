package it.chalmers.gamma.security.signin;

import it.chalmers.gamma.adapter.secondary.jdbc.secret.MasterSecret;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Browsers where the email sign-in code was entered recently, which aren't asked for one again for
 * {@link #VALIDITY}. The cookie holds, for each account, the time the email was last confirmed in
 * the browser and a MAC of it and the account. It holds no account id, and only works together with
 * the account's password. A confirmation made before the account's sessions were revoked, such as
 * by a password change or reset, no longer counts.
 */
@Component
public class TrustedBrowsers {

  public static final String COOKIE = "gamma-trusted-browser";

  public static final Duration VALIDITY = Duration.ofDays(30);

  /** Accounts remembered per browser, for computers that several people sign in on. */
  static final int MAX_ACCOUNTS = 5;

  private static final String PURPOSE = "Gamma trusted browser v1";
  private static final String ENTRY_SEPARATOR = "~";

  private final SecretKey key;
  private final UserRepository userRepository;
  private final Clock clock;

  @Autowired
  public TrustedBrowsers(MasterSecret masterSecret, UserRepository userRepository) {
    this(masterSecret.deriveHmacKey(PURPOSE), userRepository, Clock.systemUTC());
  }

  TrustedBrowsers(SecretKey key, UserRepository userRepository, Clock clock) {
    this.key = key;
    this.userRepository = userRepository;
    this.clock = clock;
  }

  /** Remembers that the account's email was confirmed in this browser at {@code confirmedAt}. */
  public void trust(
      HttpServletRequest request,
      HttpServletResponse response,
      UserId userId,
      Instant confirmedAt) {
    Instant now = this.clock.instant();
    List<String> entries = new ArrayList<>();
    entries.add(entry(userId, confirmedAt.toEpochMilli()));
    for (Entry existing : entries(request)) {
      if (entries.size() >= MAX_ACCOUNTS) {
        break;
      }
      // Drops this account's older confirmations and the ones that can't be used anymore.
      if (!existing.isFor(userId) && !existing.isExpired(now)) {
        entries.add(existing.value());
      }
    }

    ResponseCookie cookie =
        ResponseCookie.from(COOKIE, String.join(ENTRY_SEPARATOR, entries))
            .httpOnly(true)
            .secure(true)
            .sameSite("Lax")
            .path("/login")
            .maxAge(VALIDITY)
            .build();
    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
  }

  /** Whether the account's email was confirmed in this browser recently enough to skip the code. */
  public boolean isTrusted(HttpServletRequest request, UserId userId) {
    Instant now = this.clock.instant();
    Optional<Instant> confirmedAt =
        entries(request).stream()
            .filter(entry -> entry.isFor(userId) && !entry.isExpired(now))
            .map(Entry::confirmedAt)
            .max(Instant::compareTo);
    if (confirmedAt.isEmpty()) {
      return false;
    }

    Instant revokedAt;
    try {
      revokedAt = this.userRepository.sessionsRevokedAt(userId).orElse(null);
    } catch (UserRepository.UserNotFoundException e) {
      return false;
    }
    return revokedAt == null || confirmedAt.get().isAfter(revokedAt);
  }

  private List<Entry> entries(HttpServletRequest request) {
    Cookie[] cookies = request.getCookies();
    if (cookies == null) {
      return List.of();
    }
    return Arrays.stream(cookies)
        .filter(cookie -> COOKIE.equals(cookie.getName()) && cookie.getValue() != null)
        .flatMap(cookie -> Arrays.stream(cookie.getValue().split(ENTRY_SEPARATOR)))
        .map(this::parse)
        .flatMap(Optional::stream)
        .limit(MAX_ACCOUNTS)
        .toList();
  }

  private Optional<Entry> parse(String value) {
    int dot = value.indexOf('.');
    if (dot <= 0) {
      return Optional.empty();
    }
    try {
      long millis = Long.parseLong(value.substring(0, dot));
      byte[] mac = Base64.getUrlDecoder().decode(value.substring(dot + 1));
      return Optional.of(new Entry(value, millis, mac));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  private String entry(UserId userId, long confirmedAtMillis) {
    return confirmedAtMillis
        + "."
        + Base64.getUrlEncoder().withoutPadding().encodeToString(mac(userId, confirmedAtMillis));
  }

  private byte[] mac(UserId userId, long confirmedAtMillis) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(this.key);
      return mac.doFinal(
          (userId.value() + "|" + confirmedAtMillis).getBytes(StandardCharsets.US_ASCII));
    } catch (GeneralSecurityException failure) {
      throw new IllegalStateException("Could not sign the trusted browser cookie", failure);
    }
  }

  private final class Entry {

    private final String value;
    private final long confirmedAtMillis;
    private final byte[] mac;

    private Entry(String value, long confirmedAtMillis, byte[] mac) {
      this.value = value;
      this.confirmedAtMillis = confirmedAtMillis;
      this.mac = mac;
    }

    String value() {
      return this.value;
    }

    Instant confirmedAt() {
      return Instant.ofEpochMilli(this.confirmedAtMillis);
    }

    boolean isFor(UserId userId) {
      return MessageDigest.isEqual(
          this.mac, TrustedBrowsers.this.mac(userId, this.confirmedAtMillis));
    }

    /** Also treats confirmations from the future as expired, which a clock change could cause. */
    boolean isExpired(Instant now) {
      Instant confirmedAt = confirmedAt();
      return !now.isBefore(confirmedAt.plus(VALIDITY))
          || confirmedAt.isAfter(now.plus(Duration.ofMinutes(5)));
    }
  }
}
