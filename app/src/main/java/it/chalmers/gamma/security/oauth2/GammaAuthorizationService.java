package it.chalmers.gamma.security.oauth2;

import it.chalmers.gamma.app.client.domain.Client;
import it.chalmers.gamma.app.client.domain.ClientRepository;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.approval.ClientApprovalsRepository;
import it.chalmers.gamma.app.client.domain.restriction.ClientRestriction;
import it.chalmers.gamma.app.group.domain.GroupRepository;
import it.chalmers.gamma.app.group.domain.UserMembership;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import it.chalmers.gamma.security.signin.SignInAuthorizationManagers;
import java.security.Principal;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class GammaAuthorizationService implements OAuth2AuthorizationService {

  private final GammaAuthorizationRepository gammaAuthorizationRepository;
  private final ClientApprovalsRepository approvals;
  private final ClientRepository clientRepository;
  private final GroupRepository groupRepository;
  private final SignInAuthorizationManagers signIn;
  private final UserRepository userRepository;

  public GammaAuthorizationService(
      GammaAuthorizationRepository gammaAuthorizationRepository,
      ClientRepository clientRepository,
      ClientApprovalsRepository approvals,
      GroupRepository groupRepository,
      UserRepository userRepository,
      SignInAuthorizationManagers signIn) {
    this.gammaAuthorizationRepository = gammaAuthorizationRepository;
    this.clientRepository = clientRepository;
    this.approvals = approvals;
    this.groupRepository = groupRepository;
    this.userRepository = userRepository;
    this.signIn = signIn;
  }

  @Override
  @Transactional
  public void save(OAuth2Authorization authorization) {
    UserId userId = UserId.valueOf(authorization.getPrincipalName());
    // Serialize issuance with withdrawal and account deletion. A code exchange that was
    // already in flight cannot recreate a grant after it has been revoked.
    try {
      this.userRepository.lockSignInMethods(userId);
    } catch (UserRepository.UserNotFoundException e) {
      throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT);
    }
    if (!isSignInValid(authorization)
        || !this.userRepository.isActive(userId)
        || !this.clientRepository.lockForAuthorization(
            ClientUid.valueOf(authorization.getRegisteredClientId()))
        || this.clientRepository
            .get(ClientUid.valueOf(authorization.getRegisteredClientId()))
            .isEmpty()
        || ((authorization.getAccessToken() != null
                || authorization.getToken(OAuth2AuthorizationCode.class) != null)
            && !isApproved(authorization))
        || (authorization.getAccessToken() != null
            && this.gammaAuthorizationRepository.findById(authorization.getId()).isEmpty())) {
      throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT);
    }
    Authentication authentication = authorization.getAttribute(Principal.class.getName());

    if (authentication != null && authentication.isAuthenticated()) {
      Client client =
          this.clientRepository
              .get(ClientUid.valueOf(authorization.getRegisteredClientId()))
              .orElseThrow();

      // If the client has no restrictions, then any user can sign in.
      if (client.restrictions().isPresent()
          && !client.restrictions().get().superGroups().isEmpty()
          && !userPassesRestriction(
              client.restrictions().get(), UserId.valueOf(authentication.getName()))) {
        throw new UserNotAllowedRuntimeException();
      }
    }

    OAuth2Authorization authorizationToSave = authorization;
    if (authentication != null) {
      UsernamePasswordAuthenticationToken sanitizedAuthenticationToken =
          UsernamePasswordAuthenticationToken.authenticated(
              new User(authentication.getName(), "", authentication.getAuthorities()),
              null,
              authentication.getAuthorities());

      authorizationToSave =
          OAuth2Authorization.from(authorization)
              .attribute(Principal.class.getName(), sanitizedAuthenticationToken)
              .build();
    }

    gammaAuthorizationRepository.save(authorizationToSave);
  }

  private boolean userPassesRestriction(ClientRestriction restriction, UserId userId) {
    List<UserMembership> memberships = this.groupRepository.getAllByUser(userId);
    List<SuperGroupId> userSuperGroups =
        memberships.stream()
            .map(UserMembership::group)
            .map(group -> group.superGroup().id())
            .distinct()
            .toList();

    return restriction.superGroups().stream()
        .anyMatch(superGroup -> userSuperGroups.contains(superGroup.id()));
  }

  @Override
  public void remove(OAuth2Authorization authorization) {
    gammaAuthorizationRepository.remove(authorization);
  }

  @Override
  public OAuth2Authorization findById(String id) {
    return gammaAuthorizationRepository.findById(id).filter(this::isUsable).orElse(null);
  }

  @Override
  public OAuth2Authorization findByToken(String token, OAuth2TokenType tokenType) {
    if (tokenType == null) {

      return Arrays.stream(GammaAuthorizationToken.Type.values())
          .map(type -> new GammaAuthorizationToken(token, type))
          .map(gammaAuthorizationRepository::findByToken)
          .flatMap(Optional::stream)
          .filter(this::isUsable)
          .findFirst()
          .orElse(null);
    }
    return gammaAuthorizationRepository
        .findByToken(GammaAuthorizationToken.valueOf(token, tokenType))
        .filter(this::isUsable)
        .orElse(null);
  }

  private boolean isSignInValid(OAuth2Authorization authorization) {
    Authentication authentication = authorization.getAttribute(Principal.class.getName());
    if (authentication == null) {
      return false;
    }
    AuthorizationResult result = this.signIn.signedInUser().authorize(() -> authentication, null);
    return result != null && result.isGranted();
  }

  private boolean isApproved(OAuth2Authorization authorization) {
    return this.approvals.isApprovedByUser(
        UserId.valueOf(authorization.getPrincipalName()),
        ClientUid.valueOf(authorization.getRegisteredClientId()));
  }

  private boolean isUsable(OAuth2Authorization authorization) {
    return isSignInValid(authorization)
        && this.userRepository.isActive(UserId.valueOf(authorization.getPrincipalName()))
        && this.clientRepository
            .get(ClientUid.valueOf(authorization.getRegisteredClientId()))
            .isPresent()
        && (authorization.getAccessToken() == null || isApproved(authorization));
  }

  public static class UserNotAllowedRuntimeException extends RuntimeException {}
}
