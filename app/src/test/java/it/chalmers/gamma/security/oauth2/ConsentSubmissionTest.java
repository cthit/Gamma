package it.chalmers.gamma.security.oauth2;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.PostgresTest;
import it.chalmers.gamma.adapter.secondary.jdbc.apikey.ApiKeyRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.client.ClientRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.client.approvals.ClientApprovalsRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.client.approvals.JdbcApprovedClients;
import it.chalmers.gamma.adapter.secondary.jdbc.datadeletion.DataDeletionRequestRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.datadeletion.JdbcDeletionClients;
import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcDirectoryQueries;
import it.chalmers.gamma.adapter.secondary.jdbc.oauth2.JdbcAuthorizations;
import it.chalmers.gamma.adapter.secondary.jdbc.secret.MasterSecret;
import it.chalmers.gamma.adapter.secondary.jdbc.signin.JdbcSignInRequirements;
import it.chalmers.gamma.adapter.secondary.jdbc.user.JdbcAccountSecurity;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.client.ClientGrantPolicy;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.approval.ClientGrants;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.consent.ApprovedClients;
import it.chalmers.gamma.app.consent.ClientApprovals;
import it.chalmers.gamma.app.datadeletion.DataDeletionRecorder;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionReason;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequestRepository;
import it.chalmers.gamma.app.oauth2.AuthorizationRevocations;
import it.chalmers.gamma.app.user.ProfilePolicy;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.CredentialRepository;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.security.signin.SignInAuthorizationManagers;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationConsentAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationConsentAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.context.AuthorizationServerContext;
import org.springframework.security.oauth2.server.authorization.context.AuthorizationServerContextHolder;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.transaction.support.TransactionTemplate;

class ConsentSubmissionTest extends PostgresTest {
  private record Member(GammaUser gammaUser, boolean isAdmin) implements Actor.SignedIn {}

  private ClientUid client;
  private DataDeletionRequestRepository deletions;
  private OAuth2AuthorizationService grants;
  private OAuth2AuthorizationConsentAuthenticationProvider spring;
  private AuthenticationProvider submission;
  private OAuth2AuthorizationConsentAuthenticationToken request;
  private String grantId;

  @Override
  protected void configure() {
    context.registerBean(
        ProfilePolicy.class,
        () -> new ProfilePolicy(() -> null, context.getBean(ClientGrants.class)));
    context.registerBean(MasterSecret.class, () -> new MasterSecret(new byte[MasterSecret.BYTES]));
    context.registerBean(BCryptPasswordEncoder.class, () -> new BCryptPasswordEncoder(4));
    context.registerBean(
        AccessGuard.class, () -> new AccessGuard(() -> new Member(seededAccount(), false), null));
    context.registerBean(
        SignInAuthorizationManagers.class,
        () -> new SignInAuthorizationManagers(new JdbcSignInRequirements(db), null));
    context.register(
        JdbcAccountSecurity.class,
        JdbcAuthorizations.class,
        ClientRepositoryAdapter.class,
        ApiKeyRepositoryAdapter.class,
        JdbcDirectoryQueries.class,
        ClientGrantPolicy.class,
        ClientApprovalsRepositoryAdapter.class,
        JdbcApprovedClients.class,
        JdbcDeletionClients.class,
        DataDeletionRequestRepositoryAdapter.class,
        DataDeletionRecorder.class,
        ClientApprovals.class,
        GammaAuthorizationConsentService.class,
        GammaRegisteredClientRepository.class,
        GammaAuthorizationService.class);
  }

  @BeforeEach
  void prepareReapproval() {
    client = client("Official", null);
    db.update(
        "INSERT INTO g_client_scope(client_uid,scope,created_at) VALUES (?,'PROFILE',now())",
        client.value());
    db.update(
        "INSERT INTO g_withdrawn_client_contact(user_id,client_uid) VALUES (?,?)",
        user.value(),
        client.value());
    db.execute("TRUNCATE g_data_deletion_request");
    deletions = context.getBean(DataDeletionRequestRepository.class);
    deletions.create(
        user,
        new Cid("alice"),
        client,
        new PrettyName("Official"),
        DataDeletionReason.APPROVAL_REVOKED);
    var clients = context.getBean(RegisteredClientRepository.class);
    var registered = clients.findById(client.getValue());
    var principal =
        UsernamePasswordAuthenticationToken.authenticated(
            user.value().toString(),
            null,
            List.of(
                FactorGrantedAuthority.withAuthority(FactorGrantedAuthority.WEBAUTHN_AUTHORITY)
                    .build()));
    var state = UUID.randomUUID().toString();
    var authorization =
        OAuth2AuthorizationRequest.authorizationCode()
            .authorizationUri("https://gamma.example.org/oauth2/authorize")
            .redirectUri(registered.getRedirectUris().iterator().next())
            .clientId(registered.getClientId())
            .scopes(registered.getScopes())
            .state("client-state")
            .build();
    var grant =
        OAuth2Authorization.withRegisteredClient(registered)
            .principalName(principal.getName())
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .attribute(Principal.class.getName(), principal)
            .attribute(OAuth2AuthorizationRequest.class.getName(), authorization)
            .attribute("state", state)
            .build();
    grantId = grant.getId();
    grants = context.getBean(OAuth2AuthorizationService.class);
    grants.save(grant);
    spring =
        new OAuth2AuthorizationConsentAuthenticationProvider(
            clients, grants, context.getBean(OAuth2AuthorizationConsentService.class));
    var providers = new ArrayList<AuthenticationProvider>(List.of(spring));
    TransactionalConsentProvider.install(
        providers, new TransactionTemplate(context.getBean(JdbcTransactionManager.class)), grants);
    submission = providers.getFirst();
    request =
        new OAuth2AuthorizationConsentAuthenticationToken(
            authorization.getAuthorizationUri(),
            registered.getClientId(),
            principal,
            state,
            Set.of("profile"),
            Map.of());
    assertTrue(submission.supports(request.getClass()));
  }

  private Authentication submit() {
    return answer(request);
  }

  private Authentication answer(OAuth2AuthorizationConsentAuthenticationToken decision) {
    AuthorizationServerContextHolder.setContext(
        new AuthorizationServerContext() {
          public String getIssuer() {
            return "https://gamma.example.org";
          }

          public AuthorizationServerSettings getAuthorizationServerSettings() {
            return AuthorizationServerSettings.builder().issuer(getIssuer()).build();
          }
        });
    try {
      return submission.authenticate(decision);
    } finally {
      AuthorizationServerContextHolder.resetContext();
    }
  }

  private void checkConsent(boolean approved) {
    assertEquals(approved, context.getBean(ClientGrants.class).isApprovedByUser(user, client));
    assertEquals(approved, context.getBean(ApprovedClients.class).withdrawn(user).isEmpty());
    assertEquals(approved, deletions.getOpenFor(user).getFirst().isReApproved());
  }

  private void decline() {
    var denied =
        new OAuth2AuthorizationConsentAuthenticationToken(
            request.getAuthorizationUri(),
            request.getClientId(),
            (Authentication) request.getPrincipal(),
            request.getState(),
            Set.of(),
            Map.of());
    var failure =
        assertThrows(
            OAuth2AuthorizationCodeRequestAuthenticationException.class, () -> answer(denied));
    assertEquals("access_denied", failure.getError().getErrorCode());
    var callback = failure.getAuthorizationCodeRequestAuthentication();
    assertNotNull(callback);
    assertEquals("client-state", callback.getState());
    assertNotNull(callback.getRedirectUri());
    assertNull(grants.findById(grantId));
    var replay = assertThrows(OAuth2AuthenticationException.class, this::submit);
    assertEquals("invalid_request", replay.getError().getErrorCode());
  }

  @Test
  void decliningConsumesThePendingRequestWithoutReapproving() {
    decline();
    checkConsent(false);
  }

  @Test
  void anotherPrincipalCannotDeclineTheUsersPendingRequest() {
    var other =
        UsernamePasswordAuthenticationToken.authenticated(
            hidden.value().toString(), null, List.of());
    var denied =
        new OAuth2AuthorizationConsentAuthenticationToken(
            request.getAuthorizationUri(),
            request.getClientId(),
            other,
            request.getState(),
            Set.of(),
            Map.of());
    var failure =
        assertThrows(
            OAuth2AuthorizationCodeRequestAuthenticationException.class, () -> answer(denied));
    assertEquals("invalid_request", failure.getError().getErrorCode());
    assertNull(failure.getAuthorizationCodeRequestAuthentication().getRedirectUri());
    checkConsent(false);
    assertTrue(submit().isAuthenticated());
  }

  @Test
  void anotherTabsApprovalCannotTurnAnExplicitDenialIntoACode() {
    context.getBean(ClientApprovals.class).grant(user, client, Set.of("openid", "profile"));
    decline();
    checkConsent(true);
  }

  @Test
  void withdrawalDeletesThePersistedCodeEvenIfConsentIsImmediatelyGrantedAgain() {
    assertTrue(submit().isAuthenticated());
    var store = context.getBean(GammaAuthorizationRepository.class);
    assertTrue(store.findById(grantId).isPresent());
    var consent = context.getBean(ClientApprovals.class);
    consent.deleteUserApproval(client.value());
    assertTrue(store.findById(grantId).isEmpty());
    consent.grant(user, client, Set.of("openid", "profile"));
    assertTrue(context.getBean(ClientGrants.class).isApprovedByUser(user, client));
    assertNull(grants.findById(grantId));
  }

  @Test
  void successfulSubmissionCommitsConsentAndCodeTogether() {
    assertTrue(submit().isAuthenticated());
    assertNotNull(grants.findById(grantId).getToken(OAuth2AuthorizationCode.class));
    checkConsent(true);
  }

  @Test
  void aCodeIsWithdrawnWithoutTheChecksForIssuingAndQuietlyOnceItsGrantIsGone() {
    assertTrue(submit().isAuthenticated());
    var issued = grants.findById(grantId);
    var code = issued.getToken(OAuth2AuthorizationCode.class).getToken();
    var withdrawn = OAuth2Authorization.from(issued).invalidate(code).build();
    db.update("DELETE FROM g_user_approval WHERE client_uid=?", client.value());

    grants.save(withdrawn);
    grants.save(withdrawn);

    var stored = context.getBean(GammaAuthorizationRepository.class).findById(grantId);
    assertTrue(stored.orElseThrow().getToken(OAuth2AuthorizationCode.class).isInvalidated());
    context.getBean(AuthorizationRevocations.class).revokeUser(user);
    grants.save(withdrawn);
    assertNull(grants.findById(grantId));
    assertThrows(OAuth2AuthenticationException.class, () -> grants.save(issued));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void revokedPendingStateCannotReapproveTheClient(boolean revokeAccount) throws Exception {
    var loaded = new CompletableFuture<Void>();
    var resume = new CompletableFuture<Void>();
    spring.setAuthorizationConsentCustomizer(context -> {
      loaded.complete(null);
      resume.orTimeout(10, TimeUnit.SECONDS).join();
    });
    try (var executor = Executors.newSingleThreadExecutor()) {
      var pending = executor.submit(this::submit);
      try {
        loaded.get(10, TimeUnit.SECONDS);
        if (revokeAccount) context.getBean(CredentialRepository.class).revokeSessions(user);
        else context.getBean(AuthorizationRevocations.class).revokeApproval(user, client);
      } finally {
        resume.complete(null);
      }
      var failure = assertThrows(ExecutionException.class, () -> pending.get(10, TimeUnit.SECONDS));
      assertInstanceOf(OAuth2AuthenticationException.class, failure.getCause());
    }
    checkConsent(false);
    assertNull(grants.findById(grantId));
  }

  @Test
  void failedCodeWriteRollsBackReapprovalAndLeavesPendingStateIntact() {
    db.execute(
        "ALTER TABLE g_oauth_authorization ADD CONSTRAINT fail_code_write CHECK(false) NOT VALID");
    try {
      assertThrows(DataIntegrityViolationException.class, () -> submit());
    } finally {
      db.execute("ALTER TABLE g_oauth_authorization DROP CONSTRAINT fail_code_write");
    }
    checkConsent(false);
    assertNull(grants.findById(grantId).getToken(OAuth2AuthorizationCode.class));
    assertTrue(submit().isAuthenticated());
    checkConsent(true);
  }
}
