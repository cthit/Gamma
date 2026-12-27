package it.chalmers.gamma.app.authentication;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.ApiKeyScope;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.approval.ClientGrants;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class AccessGuard {
  private static final Logger LOGGER = LoggerFactory.getLogger(AccessGuard.class);

  private final CurrentActor actors;
  private final ClientOwnership clients;

  public AccessGuard(CurrentActor actors, ClientOwnership clients) {
    this.actors = actors;
    this.clients = clients;
  }

  public @Nullable Actor actor() {
    return actors.current();
  }

  public Actor.SignedIn requireUser() {
    if (actor() instanceof Actor.SignedIn user) {
      return user;
    }
    throw new AccessDeniedException();
  }

  public Actor.Api requireScope(ApiKeyScope... scopes) {
    if (actor() instanceof Actor.Api api && api.hasAllScopes(scopes)) {
      return api;
    }
    throw new AccessDeniedException();
  }

  public ClientUid requireClient() {
    return requireScope(ApiKeyScope.CLIENTS_SELF)
        .clientUid()
        .orElseThrow(AccessDeniedException::new);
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
    return (actor, clients) -> actor instanceof Actor.SignedIn user && user.userId().equals(userId);
  }

  public static AccessChecker hasScope(ApiKeyScope scope) {
    return (actor, clients) -> actor instanceof Actor.Api api && api.hasScope(scope);
  }

  public static AccessChecker hasAllScopes(ApiKeyScope... scopes) {
    return (actor, clients) -> actor instanceof Actor.Api api && api.hasAllScopes(scopes);
  }

  public static AccessChecker isClientApi() {
    return (actor, clients) ->
        actor instanceof Actor.Api api
            && api.hasScope(ApiKeyScope.CLIENTS_SELF)
            && api.clientUid().isPresent();
  }

  public static AccessChecker isSpecificApi(ApiKeyId id) {
    return (actor, clients) -> actor instanceof Actor.Api api && api.keyId().equals(id);
  }

  public static AccessChecker isSignedInUser(Predicate<UserId> test) {
    return (actor, clients) -> actor instanceof Actor.SignedIn user && test.test(user.userId());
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

  public static AccessChecker userHasAcceptedClient(UserId id, ClientGrants approvals) {
    return (actor, clients) ->
        actor instanceof Actor.Api api
            && api.hasScope(ApiKeyScope.CLIENTS_SELF)
            && api.clientUid().filter(client -> approvals.isApprovedByUser(id, client)).isPresent();
  }

  public static AccessChecker ownerOfClient(ClientUid uid) {
    return (actor, clients) ->
        actor instanceof Actor.SignedIn user && clients.owns(user.userId(), uid);
  }

  public static AccessChecker ownerOfClientApi(ApiKeyId id) {
    return (actor, clients) ->
        actor instanceof Actor.SignedIn user && clients.ownsKey(user.userId(), id);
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
    boolean validate(@Nullable Actor actor, ClientOwnership clients);
  }

  public static class AccessDeniedException extends RuntimeException {
    public AccessDeniedException() {
      LOGGER.error("Access was denied.");
    }
  }
}
