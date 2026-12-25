package it.chalmers.gamma.people;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.SignInSetupAuthentication;
import static it.chalmers.gamma.people.ProfileVisibility.Access.*;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.ClientGrants;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public final class ProfilePolicy implements ProfileVisibility {
  public record OAuthGrant(UserId subject, ClientUid client, Set<String> scopes) {
    public OAuthGrant {
      scopes = Set.copyOf(scopes);
    }
  }

  private final ClientGrants grants;

  public ProfilePolicy(ClientGrants grants) {
    this.grants = grants;
  }

  @Override
  public Access access(UserId user, boolean locked) {
    return forUsers(Set.of(user)).access(user, locked);
  }

  @Override
  public ProfileVisibility forUsers(Set<UserId> users) {
    return switch (Caller.current()) {
      case Caller.Member caller ->
          (user, locked) ->
              DirectoryVisibility.forUser(caller) == DirectoryVisibility.ADMINISTRATOR
                      || caller.userId().equals(user)
                  ? EXTENDED
                  : publicAccess(locked);
      case Caller.SigningIn caller ->
          (user, locked) -> caller.userId().equals(user) ? EXTENDED : HIDDEN;
      case SignInSetupAuthentication caller ->
          (user, locked) ->
              !caller.isExpired() && caller.userId().equals(user.value()) ? EXTENDED : HIDDEN;
      case Caller.Service api ->
          switch (api.keyType()) {
            case INFO -> (user, locked) -> publicAccess(locked);
            case ACCOUNT_SCAFFOLD -> (user, locked) -> EXTENDED;
            case CLIENT -> {
              var approved =
                  api.client()
                      .map(client -> grants.approvedUsers(users, client))
                      .orElse(Set.of());
              yield (user, locked) -> approved.contains(user) ? publicAccess(locked) : HIDDEN;
            }
            case ALLOW_LIST -> (user, locked) -> HIDDEN;
          };
      case Caller.Gamma ignored ->
          (user, locked) -> DirectoryVisibility.PUBLIC.shows(locked) ? EXTENDED : HIDDEN;
      case null, default -> (user, locked) -> HIDDEN;
    };
  }

  public Access access(OAuthGrant grant, UserId user, boolean locked) {
    if (!DirectoryVisibility.PUBLIC.shows(locked)
        || !grant.subject().equals(user)
        || !grants.isApprovedByUser(user, grant.client())) return HIDDEN;
    if (grant.scopes().contains("email")) return EXTENDED;
    return grant.scopes().contains("profile") ? PUBLIC : HIDDEN;
  }

  private static Access publicAccess(boolean locked) {
    return DirectoryVisibility.PUBLIC.shows(locked) ? PUBLIC : HIDDEN;
  }
}
