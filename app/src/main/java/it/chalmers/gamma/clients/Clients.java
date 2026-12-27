package it.chalmers.gamma.clients;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.NO_HTML;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.that;
import static it.chalmers.gamma.platform.Tokens.CharacterTypes.LOWERCASE;
import static it.chalmers.gamma.platform.Tokens.CharacterTypes.NUMBERS;
import static it.chalmers.gamma.platform.Tokens.CharacterTypes.UPPERCASE;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.groups.SuperGroupId;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Rule;
import it.chalmers.gamma.platform.StorableText;
import it.chalmers.gamma.platform.Text;
import it.chalmers.gamma.platform.Tokens;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Lock;
import it.chalmers.gamma.platform.db.Texts;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Clients {
  static final Rule REDIRECT_URL =
      all(
          NOT_EMPTY,
          NO_HTML,
          that(url -> url.length() <= 256, "Must be at most 256 characters"),
          that(url -> url.indexOf('#') < 0, "Cannot contain a fragment (#)"),
          that(Clients::isUri, "Must be a valid URL"));

  static final String NO_SUCH_SUPER_GROUP =
      "A super group to restrict the client to was not found.";

  private static final String SELECT = "SELECT " + Client.COLUMNS + Client.FROM;

  record NewClient(
      String name, Text description, String redirectUrl, boolean emailScope, boolean withApiKey) {}

  record Created(ClientUid client, String secret, ApiKeys.@Nullable Credentials apiKey) {
    @Override
    public String toString() {
      return "Created[" + this.client + "]";
    }
  }

  record OwnedClient(Client client, OwnerContact owner) {}

  private final Db db;
  private final Texts texts;
  private final PasswordEncoder passwords;
  private final ApiKeys apiKeys;

  Clients(Db db, Texts texts, PasswordEncoder passwords, ApiKeys apiKeys) {
    this.db = db;
    this.texts = texts;
    this.passwords = passwords;
    this.apiKeys = apiKeys;
  }

  private static boolean isUri(String url) {
    try {
      new URI(url);
      return true;
    } catch (URISyntaxException notAUrl) {
      return false;
    }
  }

  public Optional<Client> find(ClientUid uid) {
    return this.db.find(SELECT + "WHERE c.client_uid=?", Client::read, uid);
  }

  public Optional<Client> find(String clientId) {
    if (!StorableText.isStorable(clientId)) return Optional.empty();
    return this.db.find(SELECT + "WHERE c.client_id=?", Client::read, clientId);
  }

  Client getToManage(ClientUid uid) {
    var client = find(uid);
    boolean isMine = client.map(Client::owner).filter(Caller::isMe).isPresent();
    if (!isMine && !Caller.isAdmin()) throw Refusal.denied();
    return client.orElseThrow(Client::notFound);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public Optional<Client> lockForSharedRead(ClientUid uid) {
    return this.db.find(SELECT + "WHERE c.client_uid=? FOR SHARE OF c", Client::read, uid);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void lockForGrantRevocation(List<ClientUid> clients) {
    this.db.lockShared(Lock.CLIENT_CASCADES);
    this.db.lockReferences(
        "SELECT 1 FROM g_client WHERE client_uid = ANY (?) ORDER BY client_uid", clients);
  }

  List<Client> official() {
    return this.db.list(SELECT + "WHERE c.official", Client::read);
  }

  List<Client> mine() {
    return this.db.list(SELECT + "WHERE c.created_by=?", Client::read, Caller.me());
  }

  List<OwnedClient> ownedByUsers() {
    return this.db.list(
        "SELECT "
            + Client.COLUMNS
            + ","
            + OwnerContact.COLUMNS
            + Client.FROM
            + "JOIN g_client_owner_contact o ON o.client_uid=c.client_uid",
        row -> new OwnedClient(Client.read(row), OwnerContact.read(row)));
  }

  public Optional<OwnerContact> owner(ClientUid uid) {
    return this.db.find(
        "SELECT " + OwnerContact.COLUMNS + " FROM g_client_owner_contact o WHERE o.client_uid=?",
        OwnerContact::read,
        uid);
  }

  public boolean hasAny() {
    return this.db.exists("SELECT 1 FROM g_client");
  }

  @Transactional
  Created createOfficial(NewClient client, Set<SuperGroupId> restrictedTo) {
    return create(client, null, List.copyOf(restrictedTo));
  }

  @Transactional
  Created createMine(NewClient client) {
    try {
      return create(client, Caller.me(), List.of());
    } catch (DataIntegrityViolationException e) {
      if (Db.violates(e, "g_client_created_by_fkey")) throw Person.notFound();
      throw e;
    }
  }

  private Created create(
      NewClient client, @Nullable UserId owner, List<SuperGroupId> restrictedTo) {
    var uid = ClientUid.generate();
    var secret = newSecret();
    add(
        new Client(
            uid,
            Tokens.generate(30, UPPERCASE, NUMBERS),
            this.passwords.encode(secret),
            client.redirectUrl(),
            client.name(),
            client.description(),
            owner,
            client.emailScope() ? Set.of(Scope.PROFILE, Scope.EMAIL) : Set.of(Scope.PROFILE),
            restrictedTo));
    var apiKey = client.withApiKey() ? this.apiKeys.createFor(uid, client.name()) : null;
    return new Created(uid, secret, apiKey);
  }

  @Transactional
  public void add(Client client) {
    this.db.update(
        """
        INSERT INTO g_client(client_uid,client_id,client_secret,redirect_uri,pretty_name,created_at,
                             description,official,created_by)
        VALUES(?,?,?,?,?,now(),?,?,?)
        """,
        client.uid(),
        client.clientId(),
        client.secretHash(),
        client.redirectUrl(),
        client.name(),
        this.texts.add(client.description()),
        client.isOfficial(),
        client.owner());
    this.db.update(
        """
        INSERT INTO g_client_scope(client_uid,scope,created_at)
        SELECT ?,scope,now() FROM unnest(?::text[]) AS allowed(scope)
        """,
        client.uid(),
        client.scopes());
    if (!client.restrictedTo().isEmpty()) restrict(client.uid(), client.restrictedTo());
  }

  private void restrict(ClientUid client, List<SuperGroupId> superGroups) {
    this.db.update(
        "INSERT INTO g_client_restriction(client_uid,created_at) VALUES(?,now())", client);
    try {
      this.db.update(
          """
          INSERT INTO g_client_restriction_super_group(restriction_id,super_group_id,created_at)
          SELECT ?,super_group_id,now() FROM unnest(?::uuid[]) AS chosen(super_group_id)
          ORDER BY super_group_id
          """,
          client,
          superGroups);
    } catch (DataIntegrityViolationException e) {
      if (Db.violates(e, "g_client_restriction_super_group_super_group_id_fkey")) {
        throw Refusal.field("restrictions", NO_SUCH_SUPER_GROUP);
      }
      throw e;
    }
  }

  public void upgradeSecretHashIfUnchanged(
      ClientUid uid, String clientId, String expectedRevision, String upgradedHash) {
    this.db.update(
        """
        UPDATE g_client SET client_secret=?
        WHERE client_uid=? AND client_id=?
          AND encode(sha256(convert_to(client_secret, 'UTF8')), 'hex')=?
        """,
        upgradedHash,
        uid,
        clientId,
        expectedRevision);
  }

  String resetSecret(ClientUid uid) {
    getToManage(uid);
    var secret = newSecret();
    int changed =
        this.db.update(
            "UPDATE g_client SET client_secret=? WHERE client_uid=?",
            this.passwords.encode(secret),
            uid);
    if (changed == 0) throw Client.notFound();
    return secret;
  }

  private static String newSecret() {
    return Tokens.generate(32, LOWERCASE, UPPERCASE, NUMBERS);
  }

  @Transactional
  void delete(ClientUid uid) {
    getToManage(uid);
    this.db.lockShared(Lock.CLIENT_CASCADES);
    if (this.db.update("DELETE FROM g_client WHERE client_uid=?", uid) == 0) {
      throw Client.notFound();
    }
  }
}
