package it.chalmers.gamma.access;

import it.chalmers.gamma.platform.Refusal;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class AccessGuard {
  private static final Logger LOGGER = LoggerFactory.getLogger(AccessGuard.class);

  private final ClientOwnership clients;

  public AccessGuard(ClientOwnership clients) {
    this.clients = clients;
  }

  public Caller actor() {
    return Caller.current();
  }

  public Caller.Member requireUser() {
    if (actor() instanceof Caller.Member user) {
      return user;
    }
    throw new AccessDeniedException();
  }

  public Caller.Service requireApi(ApiKeyType type) {
    if (actor() instanceof Caller.Service api && api.keyType() == type) {
      return api;
    }
    throw new AccessDeniedException();
  }

  public ClientUid requireClient() {
    return requireApi(ApiKeyType.CLIENT).client().orElseThrow(AccessDeniedException::new);
  }

  public SignInSetupAuthentication requireSetup() {
    if (actor() instanceof SignInSetupAuthentication setup && !setup.isExpired()) {
      return setup;
    }
    throw new AccessDeniedException();
  }

  public static AccessChecker isAdmin() {
    return (actor, clients) -> actor instanceof Caller.Member user && user.isAdmin();
  }

  public static AccessChecker isMe(UserId userId) {
    return (actor, clients) -> actor instanceof Caller.Member user && user.userId().equals(userId);
  }

  public static AccessChecker isApi(ApiKeyType type) {
    return (actor, clients) -> actor instanceof Caller.Service api && api.keyType() == type;
  }

  public static AccessChecker isClientApi() {
    return (actor, clients) ->
        actor instanceof Caller.Service api
            && api.keyType() == ApiKeyType.CLIENT
            && api.client().isPresent();
  }

  public static AccessChecker isSpecificApi(ApiKeyId id) {
    return (actor, clients) -> actor instanceof Caller.Service api && api.keyId().equals(id);
  }

  public static AccessChecker isSignedInUser(Predicate<UserId> test) {
    return (actor, clients) -> actor instanceof Caller.Member user && test.test(user.userId());
  }

  public static AccessChecker isSignedIn() {
    return (actor, clients) -> actor instanceof Caller.Member;
  }

  public static AccessChecker isAtSignInStep() {
    return (actor, clients) -> actor instanceof Caller.SigningIn || actor instanceof Caller.Member;
  }

  public static AccessChecker isNotSignedIn() {
    return (actor, clients) -> actor instanceof Caller.Nobody;
  }

  public static AccessChecker ownerOfClient(ClientUid uid) {
    return (actor, clients) ->
        actor instanceof Caller.Member user && clients.owns(user.userId(), uid);
  }

  public static AccessChecker ownerOfClientApi(ApiKeyId id) {
    return (actor, clients) ->
        actor instanceof Caller.Member user && clients.ownsKey(user.userId(), id);
  }

  public static AccessChecker isLocalRunner() {
    return (actor, clients) -> actor instanceof Caller.Gamma;
  }

  public void require(AccessChecker check) {
    if (!check.validate(actor(), clients)) {
      throw new AccessDeniedException();
    }
  }

  public void requireEither(AccessChecker... checks) {
    Caller current = actor();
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
    boolean validate(Caller actor, ClientOwnership clients);
  }

  public static class AccessDeniedException extends Refusal {
    public AccessDeniedException() {
      super(Kind.DENIED, denied().getMessage());
    }
  }
}
