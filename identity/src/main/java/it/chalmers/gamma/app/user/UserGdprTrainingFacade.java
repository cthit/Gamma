package it.chalmers.gamma.app.user;

import static it.chalmers.gamma.app.authentication.AccessGuard.isAdmin;
import static it.chalmers.gamma.app.authentication.AccessGuard.isMe;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.gdpr.GdprTrainedRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserGdprTrainingFacade {

  private final AccessGuard accessGuard;
  private final GdprTrainedRepository gdprTrainedRepository;

  public UserGdprTrainingFacade(
      AccessGuard accessGuard, GdprTrainedRepository gdprTrainedRepository) {
    this.accessGuard = accessGuard;
    this.gdprTrainedRepository = gdprTrainedRepository;
  }

  public record GdprTrained(Set<UUID> users, String revision) {
    GdprTrained(Set<UUID> users) {
      this(users, revisionOf(users));
    }
  }

  public GdprTrained getGdprTrained() {
    this.accessGuard.require(isAdmin());

    return trained();
  }

  @Transactional
  public void setGdprTrained(Collection<UUID> loaded, Collection<UUID> trained) {
    this.accessGuard.require(isAdmin());
    this.gdprTrainedRepository.lockChanges();

    Set<UUID> before = trained().users();
    if (!before.equals(Set.copyOf(loaded))) {
      throw new StaleDomainObjectException();
    }
    Set<UUID> after = Set.copyOf(trained);
    change(
        before,
        trained.stream().filter(user -> !before.contains(user)).toList(),
        before.stream().filter(user -> !after.contains(user)).toList());
  }

  @Transactional
  public String changeGdprTrained(
      String loadedRevision, Collection<UUID> added, Collection<UUID> removed) {
    this.accessGuard.require(isAdmin());
    this.gdprTrainedRepository.lockChanges();

    GdprTrained before = trained();
    if (!before.revision().equals(loadedRevision)) {
      throw new StaleDomainObjectException();
    }
    return change(before.users(), added, removed).revision();
  }

  private GdprTrained change(Set<UUID> before, Collection<UUID> added, Collection<UUID> removed) {
    Set<UUID> after = new HashSet<>(before);
    for (UUID userId : added) {
      if (after.add(userId)) {
        this.gdprTrainedRepository.setGdprTrainedStatus(new UserId(userId), true);
      }
    }
    for (UUID userId : removed) {
      if (after.remove(userId)) {
        this.gdprTrainedRepository.setGdprTrainedStatus(new UserId(userId), false);
      }
    }
    return new GdprTrained(after);
  }

  private GdprTrained trained() {
    return new GdprTrained(
        this.gdprTrainedRepository.getAll().stream()
            .map(UserId::value)
            .collect(Collectors.toUnmodifiableSet()));
  }

  private static String revisionOf(Set<UUID> users) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      users.stream()
          .sorted()
          .forEach(user -> digest.update(user.toString().getBytes(StandardCharsets.US_ASCII)));
      return HexFormat.of().formatHex(digest.digest(), 0, 16);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  public boolean hasGdprTraining(UUID userId) {
    UserId id = new UserId(userId);
    this.accessGuard.requireEither(isAdmin(), isMe(id));

    return this.gdprTrainedRepository.getGdprTrainedStatus(id);
  }
}
