package it.chalmers.gamma.signin;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;

/** A session as it lies in Redis, for making it old, broken or from an earlier version. */
final class StoredSession {

  private static final String PREFIX = "spring:session:sessions:";
  private static final String CONTEXT = "sessionAttr:SPRING_SECURITY_CONTEXT";

  /** How Java writes a {@link Instant}: a block of 13 bytes of the type 2. */
  private static final byte[] INSTANT = {0x77, 0x0d, 0x02};

  private final RedisConnectionFactory redis;
  private final byte[] key;
  private final byte[] expiryKey;

  StoredSession(RedisConnectionFactory redis, String id) {
    this.redis = redis;
    this.key = bytes(PREFIX + id);
    this.expiryKey = bytes(PREFIX + "expires:" + id);
  }

  /** Whether the session still works. What it held is kept for some minutes after it ended. */
  boolean isOpen() {
    try (var connection = this.redis.getConnection()) {
      return connection.keyCommands().exists(this.expiryKey);
    }
  }

  /** How long it takes until the session ends when it is not used. */
  Duration endsIn() {
    try (var connection = this.redis.getConnection()) {
      return Duration.ofSeconds(connection.keyCommands().ttl(this.expiryKey));
    }
  }

  Map<String, byte[]> fields() {
    try (var connection = this.redis.getConnection()) {
      return connection.hashCommands().hGetAll(this.key).entrySet().stream()
          .collect(
              Collectors.toMap(
                  field -> new String(field.getKey(), StandardCharsets.UTF_8),
                  Map.Entry::getValue));
    }
  }

  /** Everything in the session that is text, to look for what must not be stored. */
  String text() {
    return fields().values().stream()
        .map(value -> new String(value, StandardCharsets.ISO_8859_1))
        .collect(Collectors.joining("\n"));
  }

  void remove(String field) {
    try (var connection = this.redis.getConnection()) {
      connection.hashCommands().hDel(this.key, bytes(field));
    }
  }

  /** Moves every time in the session back: when factors were shown, codes mailed and so on. */
  void makeOlder(Duration by) {
    int changed = 0;
    try (var connection = this.redis.getConnection()) {
      for (var field : fields().entrySet()) {
        if (!field.getKey().startsWith("sessionAttr:")) continue;
        byte[] value = field.getValue();
        int times = makeOlder(value, by.toSeconds());
        if (times > 0) write(connection, field.getKey(), value);
        changed += times;
      }
    }
    if (changed == 0) throw new AssertionError("No times in the session");
  }

  private static int makeOlder(byte[] value, long seconds) {
    int found = 0;
    for (int i = 0; i + 15 <= value.length; i++) {
      if (value[i] == INSTANT[0] && value[i + 1] == INSTANT[1] && value[i + 2] == INSTANT[2]) {
        var buffer = ByteBuffer.wrap(value);
        buffer.putLong(i + 3, buffer.getLong(i + 3) - seconds);
        found++;
      }
    }
    return found;
  }

  List<String> authorities() {
    return authentication().getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
  }

  /** When a factor was shown. */
  Instant shownAt(String factor) {
    return authentication().getAuthorities().stream()
        .filter(authority -> factor.equals(authority.getAuthority()))
        .map(authority -> ((FactorGrantedAuthority) authority).getIssuedAt())
        .findFirst()
        .orElseThrow();
  }

  /** The session as sessions looked before they had a generation. */
  void withoutGeneration() {
    change(authorities ->
        authorities.removeIf(
            authority -> authority.getAuthority().startsWith("SESSION_GENERATION_")));
  }

  void alsoOfGeneration(long generation) {
    change(authorities ->
        authorities.add(new SimpleGrantedAuthority("SESSION_GENERATION_" + generation)));
  }

  /** Changes what someone who signed in with a password has shown. */
  void change(Consumer<Collection<GrantedAuthority>> change) {
    var current = authentication();
    var authorities = new ArrayList<GrantedAuthority>(current.getAuthorities());
    change.accept(authorities);
    var changed =
        UsernamePasswordAuthenticationToken.authenticated(
            current.getPrincipal(), null, authorities);
    try (var connection = this.redis.getConnection();
        var bytes = new ByteArrayOutputStream();
        var out = new ObjectOutputStream(bytes)) {
      out.writeObject(new SecurityContextImpl(changed));
      write(connection, CONTEXT, bytes.toByteArray());
    } catch (IOException error) {
      throw new AssertionError(error);
    }
  }

  Authentication authentication() {
    try (var in = new ObjectInputStream(new ByteArrayInputStream(fields().get(CONTEXT)))) {
      return ((SecurityContext) in.readObject()).getAuthentication();
    } catch (IOException | ClassNotFoundException error) {
      throw new AssertionError(error);
    }
  }

  private void write(RedisConnection connection, String field, byte[] value) {
    connection.hashCommands().hSet(this.key, bytes(field), value);
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }
}
