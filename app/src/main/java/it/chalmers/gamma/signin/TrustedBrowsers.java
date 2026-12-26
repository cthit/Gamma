package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.SessionStart;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.people.SessionState;
import it.chalmers.gamma.platform.MasterSecret;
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
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class TrustedBrowsers {

  public static final String COOKIE = "gamma-trusted-browser";

  public static final Duration VALIDITY = Duration.ofDays(30);

  static final int MAX_ACCOUNTS = 5;

  private static final String PURPOSE = "Gamma trusted browser v1";
  private static final String ENTRY_SEPARATOR = "~";

  private final SecretKey key;
  private final People people;
  private final Clock clock;

  @Autowired
  public TrustedBrowsers(MasterSecret masterSecret, People people) {
    this(masterSecret.deriveHmacKey(PURPOSE), people, Clock.systemUTC());
  }

  TrustedBrowsers(SecretKey key, People people, Clock clock) {
    this.key = key;
    this.people = people;
    this.clock = clock;
  }

  /** After they have shown that they can read their mail, unless the session was revoked. */
  void trustSignIn(Instant shownAt, HttpServletRequest request, HttpServletResponse response) {
    var session = SecurityContextHolder.getContext().getAuthentication();
    var user = UserId.valueOf(session.getName());
    this.people
        .find(user)
        .map(Person::sessions)
        .filter(sessions -> !SessionGeneration.isRevoked(session, sessions))
        .ifPresent(sessions ->
            trust(request, response, new SessionStart(user, shownAt, sessions.generation())));
  }

  public void trust(
      HttpServletRequest request, HttpServletResponse response, SessionStart confirmation) {
    Instant now = this.clock.instant();
    var userId = confirmation.userId();
    List<String> entries = new ArrayList<>();
    entries.add(entry(confirmation));
    for (Entry existing : entries(request)) {
      if (entries.size() >= MAX_ACCOUNTS) {
        break;
      }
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

  public boolean isTrusted(HttpServletRequest request, UserId userId) {
    Instant now = this.clock.instant();
    var candidates =
        entries(request).stream()
            .filter(entry -> entry.isFor(userId) && !entry.isExpired(now))
            .toList();
    if (candidates.isEmpty()) return false;
    return this.people
        .find(userId)
        .map(Person::sessions)
        .filter(sessions -> candidates.stream().anyMatch(entry -> entry.isCurrent(sessions)))
        .isPresent();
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
    String[] parts = value.split("\\.", -1);
    if (parts.length != 2 && parts.length != 3) return Optional.empty();
    try {
      long millis = Long.parseLong(parts[0]);
      Long generation = parts.length == 2 ? null : Long.valueOf(parts[1]);
      byte[] mac = Base64.getUrlDecoder().decode(parts[parts.length - 1]);
      return Optional.of(new Entry(value, millis, generation, mac));
    } catch (IllegalArgumentException invalid) {
      return Optional.empty();
    }
  }

  private String entry(SessionStart confirmation) {
    long millis = confirmation.startedAt().toEpochMilli();
    long generation = confirmation.generation();
    return millis
        + "."
        + generation
        + "."
        + Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(mac(confirmation.userId(), millis, generation));
  }

  private byte[] mac(UserId userId, long millis, Long generation) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(this.key);
      String data = userId.value() + "|" + millis + (generation == null ? "" : "|" + generation);
      return mac.doFinal(data.getBytes(StandardCharsets.US_ASCII));
    } catch (GeneralSecurityException failure) {
      throw new IllegalStateException("Could not sign the trusted browser cookie", failure);
    }
  }

  private final class Entry {

    private final String value;
    private final long confirmedAtMillis;
    private final Long generation;
    private final byte[] mac;

    private Entry(String value, long confirmedAtMillis, Long generation, byte[] mac) {
      this.generation = generation;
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
          this.mac, TrustedBrowsers.this.mac(userId, this.confirmedAtMillis, this.generation));
    }

    boolean isCurrent(SessionState state) {
      return generation == null
          ? state.acceptsLegacy(confirmedAt())
          : generation == state.generation();
    }

    boolean isExpired(Instant now) {
      Instant confirmedAt = confirmedAt();
      return !now.isBefore(confirmedAt.plus(VALIDITY))
          || confirmedAt.isAfter(now.plus(Duration.ofMinutes(5)));
    }
  }
}
