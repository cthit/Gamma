package it.chalmers.gamma.registration;

import it.chalmers.gamma.people.Cid;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

public record UserActivation(Cid cid, Instant createdAt) {

  public static final Duration LIFETIME = Duration.ofMinutes(15);

  public UserActivation {
    Objects.requireNonNull(cid);
    Objects.requireNonNull(createdAt);
  }
}
