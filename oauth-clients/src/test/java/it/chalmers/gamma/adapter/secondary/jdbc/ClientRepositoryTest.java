package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.apikey.ApiKeyRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.apikey.settings.ApiKeySettingsRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.client.ClientRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.client.JdbcClientOwnership;
import it.chalmers.gamma.adapter.secondary.jdbc.client.authority.ClientAuthorityRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcDirectoryQueries;
import it.chalmers.gamma.app.apikey.domain.ApiKey;
import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.ApiKeyRepository;
import it.chalmers.gamma.app.apikey.domain.ApiKeyScope;
import it.chalmers.gamma.app.apikey.domain.ApiKeyScopeBundle;
import it.chalmers.gamma.app.apikey.domain.ApiKeyToken;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeyDirectorySettings;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeyProvisionSettings;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeySettingsRepository;
import it.chalmers.gamma.app.client.ClientGrantPolicy;
import it.chalmers.gamma.app.client.ClientGrantPolicy.Issuance;
import it.chalmers.gamma.app.client.ClientGrantPolicy.Stage;
import it.chalmers.gamma.app.client.domain.Client;
import it.chalmers.gamma.app.client.domain.ClientId;
import it.chalmers.gamma.app.client.domain.ClientOwnerOfficial;
import it.chalmers.gamma.app.client.domain.ClientRedirectUrl;
import it.chalmers.gamma.app.client.domain.ClientRepository;
import it.chalmers.gamma.app.client.domain.ClientSecret;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.Scope;
import it.chalmers.gamma.app.client.domain.approval.ClientGrants;
import it.chalmers.gamma.app.client.domain.authority.Authority;
import it.chalmers.gamma.app.client.domain.authority.AuthorityName;
import it.chalmers.gamma.app.client.domain.authority.AuthoritySuperGroupPost;
import it.chalmers.gamma.app.client.domain.authority.ClientAuthorityRepository;
import it.chalmers.gamma.app.client.domain.restriction.ClientRestriction;
import it.chalmers.gamma.app.client.domain.restriction.ClientRestrictionId;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

class ClientRepositoryTest extends DirectoryFixture {
  private ApiKeyRepository keys;
  private ApiKeySettingsRepository settings;

  @BeforeEach
  void setUpKeys() {
    keys = context.getBean(ApiKeyRepository.class);
    settings = context.getBean(ApiKeySettingsRepository.class);
  }

  private ApiKeyId createKey(Set<ApiKeyScope> scopes, boolean restrictTypes) {
    var id = ApiKeyId.generate();
    keys.create(
        new ApiKey(
            id,
            new PrettyName("Directory"),
            new Text(),
            scopes,
            restrictTypes,
            new ApiKeyToken("{bcrypt}$test")));
    return id;
  }

  @Override
  protected void configure() {
    super.configure();
    context.registerBean(
        ClientGrants.class,
        () -> (users, client) -> users.contains(user) ? Set.of(user) : Set.of());
    context.register(
        JdbcDirectoryQueries.class,
        ClientGrantPolicy.class,
        ClientAuthorityRepositoryAdapter.class,
        ClientRepositoryAdapter.class,
        ApiKeyRepositoryAdapter.class,
        ApiKeySettingsRepositoryAdapter.class);
  }

  @Test
  void directoryAndProvisionSettingsHaveIndependentOptimisticLocking() {
    var key =
        createKey(
            Set.of(
                ApiKeyScope.SUPER_GROUPS_READ,
                ApiKeyScope.GROUPS_READ,
                ApiKeyScope.ACCOUNTS_PROVISION),
            true);
    var dir = settings.getDirectorySettings(key);
    var prov = settings.getProvisionSettings(key);
    settings.setDirectorySettings(
        key, new ApiKeyDirectorySettings(dir.version(), true, List.of(type)));
    settings.setProvisionSettings(
        key,
        new ApiKeyProvisionSettings(
            prov.version(), List.of(new ApiKeyProvisionSettings.Row(type, true))));
    assertThrows(
        StaleDomainObjectException.class,
        () ->
            settings.setDirectorySettings(
                key, new ApiKeyDirectorySettings(dir.version(), true, List.of())));
  }

  @Test
  void removingScopesClearsTheirAssociatedTypeSettings() {
    var key =
        createKey(Set.of(ApiKeyScope.SUPER_GROUPS_READ, ApiKeyScope.ACCOUNTS_PROVISION), true);
    settings.setDirectorySettings(key, new ApiKeyDirectorySettings(0, true, List.of(type)));
    settings.setProvisionSettings(
        key, new ApiKeyProvisionSettings(0, List.of(new ApiKeyProvisionSettings.Row(type, true))));

    keys.setScopes(key, 0, Set.of(ApiKeyScope.PROFILES_READ));

    assertEquals(0, settings.getDirectorySettings(key).superGroupTypes().size());
    assertEquals(0, settings.getProvisionSettings(key).superGroupTypes().size());
  }

  @Test
  void authoritiesKeepAllAssignmentsSeparateByClientAndName() throws Exception {
    var roles = context.getBean(ClientAuthorityRepository.class);
    var client = client("Official", null);
    var other = client("Other", user);
    var staff = new AuthorityName("staff");
    var empty = new AuthorityName("empty");
    var parent = group.superGroupId();
    var position = new AuthoritySuperGroupPost(parent, post.id());
    roles.create(client, staff);
    roles.create(client, empty);
    roles.create(other, staff);
    roles.save(
        new Authority(client, staff, List.of(parent), List.of(position), List.of(user, hidden)),
        List.of());

    assertEquals(Set.of(staff, empty), Set.copyOf(withinQueries(1, () -> roles.names(client))));
    assertEquals(2, withinQueries(1, () -> roles.getAllByClient(client)).size());
    assertEquals(
        new Authority(client, empty, List.of(), List.of(), List.of()),
        roles.get(client, empty).orElseThrow());
    assertEquals(Optional.empty(), roles.get(other, empty));
    assertTrue(roles.get(other, staff).orElseThrow().users().isEmpty());
    assertEquals(List.of(staff), withinQueries(1, () -> roles.getAllByUser(client, user)));
    var stored = withinQueries(1, () -> roles.get(client, staff)).orElseThrow();
    assertEquals(Set.of(hidden, user), Set.copyOf(stored.users()));
    assertEquals(List.of(parent), stored.superGroups());
    assertEquals(List.of(position), stored.superGroupPosts());
    roles.save(stored.reassign(List.of(), List.of(), List.of()), List.of(user));
    assertEquals(
        new Authority(client, staff, List.of(), List.of(), List.of(hidden)),
        roles.get(client, staff).orElseThrow());
  }

  @Test
  void unlockingSomeoneDuringARoleEditDoesNotRemoveTheirUnseenGrant() throws Exception {
    var roles = context.getBean(ClientAuthorityRepository.class);
    var client = client("Owned", user);
    var staff = new AuthorityName("staff");
    roles.create(client, staff);
    roles.save(
        new Authority(client, staff, List.of(), List.of(), List.of(user, hidden)), List.of());
    var authority = roles.get(client, staff).orElseThrow();
    db.update("UPDATE g_user SET locked=false WHERE user_id=?", hidden.value());
    roles.save(authority.reassign(List.of(), List.of(), List.of()), List.of(user));
    assertEquals(List.of(hidden), roles.get(client, staff).orElseThrow().users());
  }

  @Test
  void anAuthorityUnderEditCannotBeReplacedBeforeTheEditIsSaved() throws Exception {
    var roles = context.getBean(ClientAuthorityRepository.class);
    var client = client("Owned", user);
    var staff = new AuthorityName("staff");
    roles.create(client, staff);
    roles.save(new Authority(client, staff, List.of(), List.of(), List.of(user)), List.of());
    var tx = new TransactionTemplate(context.getBean(JdbcTransactionManager.class));
    try (var administrator = Executors.newSingleThreadExecutor()) {
      var replaced =
          tx.execute(status -> {
            var loaded = roles.lock(client, staff).orElseThrow();
            var replacement =
                administrator.submit(() -> {
                  roles.delete(client, staff);
                  roles.create(client, staff);
                  roles.save(
                      new Authority(client, staff, List.of(), List.of(), List.of(hidden)),
                      List.of());
                  return null;
                });
            assertThrows(TimeoutException.class, () -> replacement.get(300, TimeUnit.MILLISECONDS));
            roles.save(loaded.reassign(List.of(), List.of(), List.of()), List.of(user));
            return replacement;
          });
      replaced.get(10, TimeUnit.SECONDS);
    }
    assertEquals(List.of(hidden), roles.get(client, staff).orElseThrow().users());
    assertEquals(Optional.empty(), roles.lock(client, new AuthorityName("missing")));
  }

  @Test
  void clientRestrictionsRoundTripOnlyTheirOwnGroupIdentifiers() {
    var clients = context.getBean(ClientRepository.class);
    var id = ClientUid.generate();
    var parent = group.superGroupId();
    var restrictions = new ClientRestriction(ClientRestrictionId.generate(), List.of(parent));
    clients.create(
        new Client(
            id,
            ClientId.generate(),
            new ClientSecret("{bcrypt}$unused"),
            new ClientRedirectUrl("https://example.org/callback"),
            new PrettyName("Official"),
            new Text(),
            List.of(Scope.PROFILE),
            null,
            new ClientOwnerOfficial(),
            restrictions));
    assertEquals(
        Optional.of(restrictions),
        withinQueries(1, () -> clients.get(id)).orElseThrow().restrictions());
    assertTrue(
        withinQueries(1, clients::getAll)
            .getFirst()
            .restrictions()
            .orElseThrow()
            .allows(Set.of(parent)));
    var policy = context.getBean(ClientGrantPolicy.class);
    assertThrows(
        IllegalTransactionStateException.class, () -> policy.issuance(user, id, Stage.AUTHORIZED));
    var tx = new TransactionTemplate(context.getBean(JdbcTransactionManager.class));
    tx.executeWithoutResult(status -> {
      assertEquals(
          Issuance.GRANTED, withinQueries(2, () -> policy.issuance(user, id, Stage.AUTHORIZED)));
      assertEquals(Issuance.GRANTED, policy.issuance(hidden, id, Stage.CONSENT_REQUEST));
      assertEquals(Issuance.REFUSED, policy.issuance(hidden, id, Stage.AUTHORIZED));
      assertEquals(Issuance.REFUSED, policy.issuance(user, ClientUid.generate(), Stage.AUTHORIZED));
      assertEquals(
          Issuance.MEMBERSHIP_REQUIRED,
          policy.issuance(UserId.generate(), id, Stage.CONSENT_REQUEST));
    });
  }

  @Test
  void ownershipIsScopedToTheClientAndItsOwnKey() {
    var clients = new JdbcClientOwnership(db);
    var owned = client("Mine", user);
    var official = client("Official", null);
    var key = createKey(ApiKeyScopeBundle.CLIENT_DEFAULT_SCOPES, false);
    db.update(
        "INSERT INTO g_client_api_key(client_uid,api_key_id,created_at) VALUES(?,?,now())",
        owned.value(),
        key.value());
    assertTrue(clients.ownsAny(user));
    assertFalse(clients.ownsAny(hidden));
    assertTrue(clients.owns(user, owned));
    assertFalse(clients.owns(hidden, owned));
    assertFalse(clients.owns(user, official));
    assertTrue(clients.ownsKey(user, key));
    assertFalse(clients.ownsKey(hidden, key));
    assertFalse(clients.ownsKey(user, ApiKeyId.generate()));
    var linked = context.getBean(ClientRepository.class);
    assertEquals(2, withinQueries(1, linked::getAll).size());
    var mine = withinQueries(1, () -> linked.getAllUserClients(user));
    assertEquals(List.of(owned), mine.stream().map(Client::clientUid).toList());
    var credential = keys.getById(key).orElseThrow();
    assertEquals(
        owned, withinQueries(1, () -> linked.getByApiKey(credential)).orElseThrow().clientUid());
    keys.setNewGeneratedToken(key, new ApiKeyToken("{bcrypt}$rotated"));
    assertTrue(linked.getByApiKey(credential).isEmpty());
    assertEquals(
        owned, linked.getByApiKey(keys.getById(key).orElseThrow()).orElseThrow().clientUid());
  }

  @Test
  void deletingAKeyCleansUpItsTypeReferences() throws Exception {
    var id = createKey(ApiKeyScopeBundle.INFO.scopes(), true);
    settings.setDirectorySettings(id, new ApiKeyDirectorySettings(0, true, List.of(type)));
    assertEquals(List.of(type), settings.getDirectorySettings(id).superGroupTypes());
    keys.delete(id);
    assertTrue(keys.getById(id).isEmpty());
    assertEquals(
        0,
        db.queryForObject(
            "SELECT count(*) FROM g_api_key_directory_super_group_type", Integer.class));
    assertThrows(
        StaleDomainObjectException.class,
        () -> settings.setDirectorySettings(id, new ApiKeyDirectorySettings(1, true, List.of())));
  }

  @Test
  void settingsNamingATypeThatIsGoneAreRefusedWholeAndKeepWhatWasSaved() {
    var gone = new SuperGroupType("removed");
    var info = createKey(ApiKeyScopeBundle.INFO.scopes(), true);
    settings.setDirectorySettings(info, new ApiKeyDirectorySettings(0, true, List.of(type)));
    assertThrows(
        ApiKeySettingsRepository.SuperGroupTypeNotFoundRuntimeException.class,
        () ->
            settings.setDirectorySettings(
                info, new ApiKeyDirectorySettings(1, true, List.of(type, gone))));
    assertEquals(
        new ApiKeyDirectorySettings(1, true, List.of(type)), settings.getDirectorySettings(info));
    var scaffold = createKey(ApiKeyScopeBundle.ACCOUNT_SCAFFOLD.scopes(), false);
    assertThrows(
        ApiKeySettingsRepository.SuperGroupTypeNotFoundRuntimeException.class,
        () ->
            settings.setProvisionSettings(
                scaffold,
                new ApiKeyProvisionSettings(
                    0, List.of(new ApiKeyProvisionSettings.Row(gone, true)))));
    assertEquals(
        new ApiKeyProvisionSettings(0, List.of()), settings.getProvisionSettings(scaffold));
  }

  @Test
  void omittingAManagedTypeRemovesItsFlagAndReAddingItStartsUnmanaged() {
    var id = createKey(ApiKeyScopeBundle.ACCOUNT_SCAFFOLD.scopes(), false);
    var row = new ApiKeyProvisionSettings.Row(type, true);
    settings.setProvisionSettings(id, new ApiKeyProvisionSettings(0, List.of(row)));
    settings.setProvisionSettings(id, new ApiKeyProvisionSettings(1, List.of()));
    assertEquals(
        0,
        db.queryForObject(
            "SELECT count(*) FROM g_api_key_provision_super_group_type", Integer.class));
    var unmanaged = new ApiKeyProvisionSettings.Row(type, false);
    settings.setProvisionSettings(id, new ApiKeyProvisionSettings(2, List.of(unmanaged)));
    assertEquals(List.of(unmanaged), settings.getProvisionSettings(id).superGroupTypes());
  }

  @Test
  void aDeletedProvisionKeyCannotBeEdited() throws Exception {
    var id = createKey(ApiKeyScopeBundle.ACCOUNT_SCAFFOLD.scopes(), false);
    var row = new ApiKeyProvisionSettings.Row(type, true);
    settings.setProvisionSettings(id, new ApiKeyProvisionSettings(0, List.of(row)));
    var before = settings.getProvisionSettings(id);
    assertEquals(List.of(row), before.superGroupTypes());
    keys.delete(id);
    assertThrows(StaleDomainObjectException.class, () -> settings.setProvisionSettings(id, before));
  }
}
