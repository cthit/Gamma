package it.chalmers.gamma.oauth;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.clients.Scope;
import it.chalmers.gamma.deletion.DataDeletionRecorder;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Row;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Which clients people let know who they are. Spring asks here whether the consent page is needed,
 * and saves the answer.
 *
 * <p>An approval is for everything the client is registered for, never for a part of it. How it is
 * taken back is in {@link AcceptedClients}.
 */
@Service
class Consents implements OAuth2AuthorizationConsentService {

  private final Db db;
  private final People people;
  private final DataDeletionRecorder dataDeletion;

  Consents(Db db, People people, DataDeletionRecorder dataDeletion) {
    this.db = db;
    this.people = people;
    this.dataDeletion = dataDeletion;
  }

  boolean isApproved(UserId user, ClientUid client) {
    return this.db.exists(
        "SELECT 1 FROM g_user_approval WHERE user_id=? AND client_uid=?", user, client);
  }

  /** Null if the person has not approved the client. */
  @Override
  public @Nullable OAuth2AuthorizationConsent findById(String clientUid, String userId) {
    return this.db
        .find(
            """
            SELECT c.scopes FROM g_client_consent c JOIN g_user_approval a USING(client_uid)
            WHERE a.client_uid=? AND a.user_id=?
            """,
            Consents::scopes,
            ClientUid.valueOf(clientUid),
            UserId.valueOf(userId))
        .map(scopes -> {
          var consent = OAuth2AuthorizationConsent.withId(clientUid, userId);
          scopes.forEach(consent::scope);
          return consent.build();
        })
        .orElse(null);
  }

  private static Set<String> scopes(Row client) {
    return Set.copyOf(
        RegisteredClients.scopes(client.texts("scopes").stream().map(Scope::valueOf).toList()));
  }

  /** The approval and the code for the client have to be stored together. */
  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void save(OAuth2AuthorizationConsent consent) {
    var user = UserId.valueOf(consent.getPrincipalName());
    var client = ClientUid.valueOf(consent.getRegisteredClientId());
    this.people.lock(user);
    var registeredFor =
        this.db.find(
            "SELECT scopes FROM g_client_consent WHERE client_uid=? AND NOT owner_locked",
            Consents::scopes,
            client);
    if (!registeredFor.equals(Optional.of(consent.getScopes()))) throw notAvailable();
    this.db.update(
        """
        INSERT INTO g_user_approval(user_id,client_uid,created_at) VALUES(?,?,now())
        ON CONFLICT DO NOTHING
        """,
        user,
        client);
    this.db.update(
        "DELETE FROM g_withdrawn_client_contact WHERE user_id=? AND client_uid=?", user, client);
    this.dataDeletion.recordReApproval(user, client);
  }

  private static OAuth2AuthorizationCodeRequestAuthenticationException notAvailable() {
    return new OAuth2AuthorizationCodeRequestAuthenticationException(
        new OAuth2Error(
            OAuth2ErrorCodes.ACCESS_DENIED,
            "Consent is not available for this client and scope",
            null),
        null);
  }

  /** Spring would do this when someone declines, but {@link ConsentAnswers} handles that. */
  @Override
  public void remove(OAuth2AuthorizationConsent consent) {
    throw new UnsupportedOperationException();
  }

  /** The member who made a client that is not official. */
  record Owner(String name, String email, boolean locked) {
    private static Owner read(Row row) {
      return new Owner(
          "%s '%s' %s".formatted(row.text("first_name"), row.text("nick"), row.text("last_name")),
          row.text("email"),
          row.is("locked"));
    }
  }

  /** Empty if the client is official. */
  Optional<Owner> owner(ClientUid client) {
    return this.db.find(
        """
        SELECT first_name,nick,last_name,email,locked FROM g_client_owner_contact
        WHERE client_uid=?
        """,
        Owner::read,
        client);
  }
}
