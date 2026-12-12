package it.chalmers.gamma.app.authentication;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.ApiKeyType;
import it.chalmers.gamma.app.client.domain.Client;
import it.chalmers.gamma.app.client.domain.ClientRepository;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.ClientUserOwner;
import it.chalmers.gamma.app.client.domain.approval.ClientApprovalsRepository;
import it.chalmers.gamma.app.group.domain.Group;
import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class AccessGuard {
  private static final Logger LOGGER = LoggerFactory.getLogger(AccessGuard.class);

  private final CurrentActor actors;
  private final ClientRepository clients;

  public AccessGuard(CurrentActor actors, ClientRepository clients) {
    this.actors = actors;
    this.clients = clients;
  }

  public @Nullable Actor actor() {
    return actors.current();
  }

  public boolean isRevoked(@Nullable Instant revokedAt) {
    return actors.isRevoked(revokedAt);
  }

  public Actor.SignedIn requireUser() {
    if (actor() instanceof Actor.SignedIn user) {
      return user;
    }
    throw new AccessDeniedException();
  }

  public Actor.Api requireApi(ApiKeyType type) {
    if (actor() instanceof Actor.Api api && api.get().keyType() == type) {
      return api;
    }
    throw new AccessDeniedException();
  }

  public Client requireClient() {
    return requireApi(ApiKeyType.CLIENT).getClient().orElseThrow();
  }

  public Actor.Setup requireSetup() {
    if (actor() instanceof Actor.Setup setup && !setup.isExpired()) {
      return setup;
    }
    throw new AccessDeniedException();
  }

  public static AccessChecker isAdmin() {
    return (actor, clients) -> actor instanceof Actor.SignedIn user && user.isAdmin();
  }

  public static AccessChecker isMe(UserId userId) {
    return (actor, clients) ->
        actor instanceof Actor.SignedIn user && user.gammaUser().id().equals(userId);
  }

  public static AccessChecker isApi(ApiKeyType type) {
    return (actor, clients) -> actor instanceof Actor.Api api && api.get().keyType() == type;
  }

  public static AccessChecker isClientApi() {
    return isApi(ApiKeyType.CLIENT);
  }

  public static AccessChecker isSpecificApi(ApiKeyId id) {
    return (actor, clients) -> actor instanceof Actor.Api api && api.get().id().equals(id);
  }

  public static AccessChecker isSignedInUserMemberOfGroup(Group group) {
    return (actor, clients) ->
        actor instanceof Actor.SignedIn user
            && group.groupMembers().stream()
                .anyMatch(member -> member.user().equals(user.gammaUser()));
  }

  public static AccessChecker isSignedIn() {
    return (actor, clients) -> actor instanceof Actor.SignedIn;
  }

  public static AccessChecker isAtSignInStep() {
    return (actor, clients) -> actor instanceof Actor.SigningIn || actor instanceof Actor.SignedIn;
  }

  public static AccessChecker isNotSignedIn() {
    return (actor, clients) -> actor == null;
  }

  public static AccessChecker userHasAcceptedClient(
      UserId id, ClientApprovalsRepository approvals) {
    return (actor, clients) ->
        actor instanceof Actor.Api api
            && api.getClient()
                .filter(client -> approvals.isApprovedByUser(id, client.clientUid()))
                .isPresent();
  }

  public static AccessChecker ownerOfClient(ClientUid uid) {
    return (actor, clients) -> actor instanceof Actor.SignedIn user && owns(user, clients.get(uid));
  }

  public static AccessChecker ownerOfClientApi(ApiKeyId id) {
    return (actor, clients) ->
        actor instanceof Actor.SignedIn user && owns(user, clients.getByApiKey(id));
  }

  private static boolean owns(Actor.SignedIn user, Optional<Client> client) {
    return client.isPresent()
        && client.get().owner() instanceof ClientUserOwner(UserId owner)
        && owner.equals(user.gammaUser().id());
  }

  public static AccessChecker isLocalRunner() {
    return (actor, clients) -> actor instanceof Actor.LocalRunner;
  }

  public void require(AccessChecker check) {
    if (!check.validate(actor(), clients)) {
      throw new AccessDeniedException();
    }
  }

  public void requireEither(AccessChecker... checks) {
    Actor current = actor();
    for (AccessChecker check : checks) {
      if (check.validate(current, clients)) {
        return;
      }
    }
    throw new AccessDeniedException();
  }

  public void requireAll(AccessChecker... checks) {
    for (AccessChecker check : checks) {
      require(check);
    }
  }

  @FunctionalInterface
  public interface AccessChecker {
    boolean validate(@Nullable Actor actor, ClientRepository clients);
  }

  public static class AccessDeniedException extends RuntimeException {
    public AccessDeniedException() {
      LOGGER.error("Access was denied.");
    }
  }
}
