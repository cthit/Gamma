package it.chalmers.gamma.app.user;

import static it.chalmers.gamma.app.authentication.AccessGuard.isAdmin;
import static it.chalmers.gamma.app.authentication.AccessGuard.isMe;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.gdpr.GdprTrainedRepository;
import java.util.Collection;
import java.util.List;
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

  public List<UUID> getGdprTrained() {
    this.accessGuard.require(isAdmin());

    return this.gdprTrainedRepository.getAll().stream().map(UserId::value).toList();
  }

  /**
   * Makes {@code trained} the users who are GDPR trained, changing only those whose training
   * changed. {@code loaded} is who was GDPR trained when the change was started: when someone else
   * has changed who is since, nothing is changed, so that their change isn't undone unseen.
   *
   * @throws StaleDomainObjectException when who is GDPR trained is no longer {@code loaded}
   */
  @Transactional
  public void setGdprTrained(Collection<UUID> loaded, Collection<UUID> trained) {
    this.accessGuard.require(isAdmin());
    this.gdprTrainedRepository.lockChanges();

    Set<UUID> before =
        this.gdprTrainedRepository.getAll().stream().map(UserId::value).collect(Collectors.toSet());
    if (!before.equals(Set.copyOf(loaded))) {
      throw new StaleDomainObjectException();
    }
    Set<UUID> after = Set.copyOf(trained);

    for (UUID userId : trained) {
      if (!before.contains(userId)) {
        this.gdprTrainedRepository.setGdprTrainedStatus(new UserId(userId), true);
      }
    }
    for (UUID userId : before) {
      if (!after.contains(userId)) {
        this.gdprTrainedRepository.setGdprTrainedStatus(new UserId(userId), false);
      }
    }
  }

  public boolean hasGdprTraining(UUID userId) {
    UserId id = new UserId(userId);
    this.accessGuard.requireEither(isAdmin(), isMe(id));

    return this.gdprTrainedRepository.getGdprTrainedStatus(id);
  }
}
