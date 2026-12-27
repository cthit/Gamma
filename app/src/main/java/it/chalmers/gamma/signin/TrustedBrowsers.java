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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class TrustedBrowsers {

  static final String COOKIE = "gamma-trusted-browser";
  public static final Duration VALIDITY = Duration.ofDays(30);

  private static final int MAX_ACCOUNTS = 5;
  private static final String BETWEEN_ENTRIES = "~";

  private static final Duration CLOCK_DIFFERENCE = Duration.ofMinutes(5);

  private final SecretKey key;
  private final People people;

  TrustedBrowsers(MasterSecret secret, People people) {
    this.key = secret.deriveHmacKey("Gamma trusted browser v1");
    this.people = people;
  }

  boolean isTrusted(HttpServletRequest request, UserId user) {
    var entries =
        entries(request).stream()
            .filter(entry -> isSignedFor(user, entry) && !entry.isExpired())
            .toList();
    if (entries.isEmpty()) return false;
    return this.people
        .find(user)
        .map(Person::sessions)
        .filter(sessions -> entries.stream().anyMatch(entry -> entry.isCurrent(sessions)))
        .isPresent();
  }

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

  public void trust(HttpServletRequest request, HttpServletResponse response, SessionStart start) {
    var entries = new ArrayList<String>();
    entries.add(signed(start));
    entries(request).stream()
        .filter(entry -> !isSignedFor(start.userId(), entry) && !entry.isExpired())
        .map(Entry::text)
        .limit(MAX_ACCOUNTS - 1)
        .forEach(entries::add);
    var cookie =
        ResponseCookie.from(COOKIE, String.join(BETWEEN_ENTRIES, entries))
            .httpOnly(true)
            .secure(true)
            .sameSite("Lax")
            .path("/login")
            .maxAge(VALIDITY)
            .build();
    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
  }

  private record Entry(
      String text, long trustedAtMillis, @Nullable Long generation, byte[] signature) {

    static Optional<Entry> read(String text) {
      String[] parts = text.split("\\.", -1);
      if (parts.length != 2 && parts.length != 3) return Optional.empty();
      try {
        return Optional.of(
            new Entry(
                text,
                Long.parseLong(parts[0]),
                parts.length == 2 ? null : Long.valueOf(parts[1]),
                Base64.getUrlDecoder().decode(parts[parts.length - 1])));
      } catch (IllegalArgumentException notAnEntry) {
        return Optional.empty();
      }
    }

    private Instant trustedAt() {
      return Instant.ofEpochMilli(this.trustedAtMillis);
    }

    boolean isExpired() {
      var now = Instant.now();
      return !now.isBefore(trustedAt().plus(VALIDITY))
          || trustedAt().isAfter(now.plus(CLOCK_DIFFERENCE));
    }

    boolean isCurrent(SessionState sessions) {
      return this.generation == null
          ? sessions.acceptsLegacy(trustedAt())
          : this.generation == sessions.generation();
    }
  }

  private static List<Entry> entries(HttpServletRequest request) {
    Cookie[] cookies = request.getCookies();
    if (cookies == null) return List.of();
    return Arrays.stream(cookies)
        .filter(cookie -> COOKIE.equals(cookie.getName()) && cookie.getValue() != null)
        .flatMap(cookie -> Arrays.stream(cookie.getValue().split(BETWEEN_ENTRIES)))
        .map(Entry::read)
        .flatMap(Optional::stream)
        .limit(MAX_ACCOUNTS)
        .toList();
  }

  private String signed(SessionStart start) {
    long millis = start.startedAt().toEpochMilli();
    var signature = signature(start.userId(), millis, start.generation());
    return millis
        + "."
        + start.generation()
        + "."
        + Base64.getUrlEncoder().withoutPadding().encodeToString(signature);
  }

  private boolean isSignedFor(UserId user, Entry entry) {
    return MessageDigest.isEqual(
        entry.signature(), signature(user, entry.trustedAtMillis(), entry.generation()));
  }

  private byte[] signature(UserId user, long millis, @Nullable Long generation) {
    String signed = user.value() + "|" + millis + (generation == null ? "" : "|" + generation);
    try {
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(this.key);
      return mac.doFinal(signed.getBytes(StandardCharsets.US_ASCII));
    } catch (GeneralSecurityException failure) {
      throw new IllegalStateException("Could not sign the trusted browser cookie", failure);
    }
  }
}
