package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.accountscaffold.JdbcAccountScaffold;
import it.chalmers.gamma.adapter.secondary.jdbc.apikey.ApiKeyRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.apikey.settings.ApiKeySettingsRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.client.ClientRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.client.JdbcClientOwnership;
import it.chalmers.gamma.adapter.secondary.jdbc.client.approvals.ClientApprovalsRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.client.authority.ClientAuthorityRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcApiDirectoryQueries;
import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcDirectoryQueries;
import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcDirectoryReferences;
import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcInfoQueries;
import it.chalmers.gamma.adapter.secondary.jdbc.user.JdbcProfileQueries;
import it.chalmers.gamma.app.apikey.domain.ApiKey;
import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.ApiKeyRepository;
import it.chalmers.gamma.app.apikey.domain.ApiKeyScope;
import it.chalmers.gamma.app.apikey.domain.ApiKeyScopeBundle;
import it.chalmers.gamma.app.apikey.domain.ApiKeyToken;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeyDirectorySettings;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeyProvisionSettings;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeySettingsRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.authentication.CurrentActor;
import it.chalmers.gamma.app.client.ClientAuthorityFacade;
import it.chalmers.gamma.app.client.ClientAuthorityFacade.AuthorityMembers;
import it.chalmers.gamma.app.client.ClientFacade;
import it.chalmers.gamma.app.client.domain.ClientRepository;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.approval.ClientApprovalsRepository;
import it.chalmers.gamma.app.client.domain.approval.ClientGrants;
import it.chalmers.gamma.app.client.domain.authority.Authority;
import it.chalmers.gamma.app.client.domain.authority.AuthorityName;
import it.chalmers.gamma.app.client.domain.authority.ClientAuthorityRepository;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.directory.ApiDirectory;
import it.chalmers.gamma.app.directory.DirectoryReferences;
import it.chalmers.gamma.app.directory.InfoDirectory;
import it.chalmers.gamma.app.directory.MembershipQueries;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.post.domain.EmailPrefix;
import it.chalmers.gamma.app.supergroup.domain.SuperGroup;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import it.chalmers.gamma.app.user.ProfilePolicy;
import it.chalmers.gamma.app.user.ProfileQueries;
import it.chalmers.gamma.app.user.PublicProfiles;
import it.chalmers.gamma.app.user.UserProfiles;
import it.chalmers.gamma.app.user.domain.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.*;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;

class ScopedDirectoryIntegrationTest extends DirectoryFixture {
  private record Api(ApiKeyId keyId, Set<ApiKeyScope> scopes, Optional<ClientUid> clientUid)
      implements Actor.Api {
    Api(ApiKeyId key, Set<ApiKeyScope> scopes) {
      this(key, scopes, Optional.empty());
    }
  }

  private record Viewer(UserId userId, boolean isAdmin) implements Actor.SignedIn {}

  private Actor actor;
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
    context.registerBean(CurrentActor.class, () -> () -> actor);
    context.register(
        ApiKeyRepositoryAdapter.class,
        ApiKeySettingsRepositoryAdapter.class,
        JdbcClientOwnership.class,
        ClientApprovalsRepositoryAdapter.class,
        JdbcDirectoryReferences.class,
        JdbcApiDirectoryQueries.class,
        ApiDirectory.class,
        ClientAuthorityRepositoryAdapter.class,
        JdbcProfileQueries.class,
        ProfilePolicy.class,
        AccessGuard.class,
        ClientAuthorityFacade.class,
        ClientRepositoryAdapter.class);
    context.registerBean(
        ClientFacade.class,
        () ->
            new ClientFacade(
                context.getBean(AccessGuard.class),
                context.getBean(ClientRepository.class),
                context.getBean(DirectoryReferences.class),
                context.getBean(PublicProfiles.class),
                PasswordEncoderFactories.createDelegatingPasswordEncoder()));
    context.registerBean(
        UserProfiles.class,
        () ->
            new UserProfiles(
                context.getBean(AccessGuard.class),
                context.getBean(ProfileQueries.class),
                afterAnotherRequest(new JdbcDirectoryQueries(db)),
                context.getBean(ClientGrants.class)));
  }

  private Runnable anotherRequest = () -> {};

  private MembershipQueries afterAnotherRequest(MembershipQueries directory) {
    return new MembershipQueries() {
      @Override
      public List<Membership> memberships(UserId user) {
        anotherRequest.run();
        return directory.memberships(user);
      }

      @Override
      public List<Membership> membershipsForInfoKey(UserId user, ApiKeyId key) {
        anotherRequest.run();
        return directory.membershipsForInfoKey(user, key);
      }

      @Override
      public Set<SuperGroupId> superGroupsOf(UserId user) {
        return directory.superGroupsOf(user);
      }
    };
  }

  @AfterEach
  void finishOtherRequests() {
    anotherRequest = () -> {};
  }

  @Test
  void aClientNeverReceivesAMembershipAddedAfterItsApprovalWasWithdrawn() throws Exception {
    var grants = context.getBean(ClientApprovalsRepository.class);
    var profiles = context.getBean(UserProfiles.class);
    var client = client("Directory", null);
    grants.addClientApproval(user, client);
    actor =
        new Api(ApiKeyId.generate(), ApiKeyScopeBundle.CLIENT_DEFAULT_SCOPES, Optional.of(client));
    var later = addPost(2);
    anotherRequest =
        () ->
            CompletableFuture.runAsync(
                    () -> {
                      grants.deleteUserApproval(client, user);
                      groups.save(
                          group.withGroupMembers(
                              List.of(
                                  member(user, post), member(user, later), member(hidden, post))));
                    })
                .join();

    var answer = profiles.withGroupsForApiKey(user.value()).orElseThrow();

    assertEquals(
        List.of(post.id().value()),
        answer.groups().stream().map(membership -> membership.post().id()).toList());
    anotherRequest = () -> {};
    assertEquals(2, new JdbcDirectoryQueries(db).memberships(user).size());
    assertThrows(
        AccessGuard.AccessDeniedException.class, () -> profiles.withGroupsForApiKey(user.value()));
  }

  @Test
  void theListOfUserClientsCostsTheSameForOneOwnerAsForMany() {
    var clients = context.getBean(ClientFacade.class);
    actor = new Viewer(user, true);
    client("Official", null);
    var first = client("First", user);

    var one = withinQueries(3, clients::getUserClients);

    assertEquals(List.of(first.value()), one.stream().map(c -> c.client().clientUid()).toList());
    assertEquals("alice@example.org", one.getFirst().ownerEmail());
    for (int i = 0; i < 20; i++) {
      var owner = UserId.generate();
      insertUser(owner, "owner" + i, false);
      client("Client " + i, owner);
    }

    var many = withinQueries(3, clients::getUserClients);

    assertEquals(21, many.size());
    assertEquals(21, many.stream().map(ClientFacade.UserClient::ownerEmail).distinct().count());
    actor = new Viewer(hidden, false);
    assertThrows(AccessGuard.AccessDeniedException.class, clients::getUserClients);
  }

  private ClientFacade.NewClient restrictedTo(String name, List<UUID> superGroups) {
    return new ClientFacade.NewClient(
        "https://example.org/callback",
        name,
        "Beskrivning",
        "Description",
        false,
        false,
        new ClientFacade.NewClientRestrictions(superGroups));
  }

  @Test
  void anOfficialClientCostsTheSameToRestrictToOneSuperGroupAsToMany() {
    var clients = context.getBean(ClientFacade.class);
    actor = new Viewer(user, true);
    var first = group.superGroupId().value();
    var many = new ArrayList<>(List.of(first, first));
    for (int i = 0; i < 6; i++) {
      var id = SuperGroupId.generate();
      parents.save(
          new SuperGroup(
              id, 0, new Name("extra" + i), new PrettyName("Extra " + i), type, new Text()));
      many.add(id.value());
    }

    var one =
        withinQueries(7, () -> clients.createOfficialClient(restrictedTo("One", List.of(first))));
    var several =
        withinQueries(7, () -> clients.createOfficialClient(restrictedTo("Several", many)));

    assertEquals(1, one.client().restriction().superGroups().size());
    assertEquals(7, several.client().restriction().superGroups().size());
    assertEquals(
        7,
        clients.get(several.client().clientUid()).orElseThrow().restriction().superGroups().size());
    many.add(UUID.randomUUID());
    assertThrows(
        ClientRepository.SuperGroupNotFoundRuntimeException.class,
        () -> clients.createOfficialClient(restrictedTo("Gone", many)));
    assertEquals(
        0,
        db.queryForObject("SELECT count(*) FROM g_client WHERE pretty_name='Gone'", Integer.class));
  }

  @Test
  void clientAuthorityLoadsOneBatchOfCurrentApprovalsAndEditorsPreserveUnseenAssignments()
      throws Exception {
    var roles = context.getBean(ClientAuthorityRepository.class);
    var grants = context.getBean(ClientApprovalsRepository.class);
    var authorities = context.getBean(ClientAuthorityFacade.class);
    var client = client("Directory", user);
    var staff = new AuthorityName("staff");
    var other = UserId.generate();
    insertUser(other, "carol", false);
    roles.create(client, staff);
    roles.save(
        new Authority(client, staff, List.of(), List.of(), List.of(user, hidden, other)),
        List.of());
    grants.addClientApproval(user, client);
    grants.addClientApproval(hidden, client);
    grants.addClientApproval(other, client("Unrelated", null));
    actor =
        new Api(ApiKeyId.generate(), ApiKeyScopeBundle.CLIENT_DEFAULT_SCOPES, Optional.of(client));
    var detail = withinQueries(4, () -> authorities.getClientAuthority("staff")).orElseThrow();
    assertEquals(
        List.of(user.value()), detail.users().stream().map(profile -> profile.id()).toList());
    actor =
        new Api(
            ApiKeyId.generate(),
            Set.of(ApiKeyScope.CLIENTS_SELF, ApiKeyScope.PROFILES_READ),
            Optional.of(client));
    var withProfiles = authorities.getClientAuthority("staff").orElseThrow();
    assertEquals(
        List.of(user.value()), withProfiles.users().stream().map(profile -> profile.id()).toList());
    assertTrue(authorities.getApprovedUserAuthorities(other.value()).isEmpty());
    assertEquals(
        List.of("staff"), authorities.getApprovedUserAuthorities(user.value()).orElseThrow());

    grants.deleteUserApproval(client, user);
    assertTrue(
        withinQueries(4, () -> authorities.getClientAuthority("staff"))
            .orElseThrow()
            .users()
            .isEmpty());

    actor = viewer(false);
    var editable = withinQueries(3, () -> authorities.getAll(client.value())).getFirst();
    assertEquals(
        Set.of(user.value(), other.value()),
        Set.copyOf(editable.users().stream().map(profile -> profile.id()).toList()));
    var loaded = new AuthorityMembers(List.of(), List.of(), List.of(user.value(), other.value()));
    var empty = new AuthorityMembers(List.of(), List.of(), List.of());
    authorities.setMembers(client.value(), "staff", loaded, empty);
    assertEquals(List.of(hidden), roles.get(client, staff).orElseThrow().users());
    assertTrue(authorities.getAll(client.value()).getFirst().users().isEmpty());
    actor = viewer(true);
    assertEquals(
        hidden.value(), authorities.getAll(client.value()).getFirst().users().getFirst().id());
  }

  @Test
  void infoDirectoryKeepsEmptyTypesAndOnlyShowsPermittedPublicMemberships() throws Exception {
    var info = directory();
    db.update(
        "INSERT INTO g_super_group_type(super_group_type_name,created_at) VALUES(?,now())",
        "spare");
    var key = createKey(ApiKeyScopeBundle.INFO.scopes(), true);
    actor = new Api(key, ApiKeyScopeBundle.INFO.scopes());
    assertTrue(info.groups().isEmpty());
    settings.setDirectorySettings(key, new ApiKeyDirectorySettings(0, true, List.of(type)));
    posts.save(post.id(), post.version(), post.name(), new EmailPrefix("board"));
    groups.setBannerUri(group.id(), Optional.of(new ImageUri("board.png")), g -> {});
    var types = withinQueries(1, info::groups);
    assertEquals(1, types.size());
    var roster = types.getFirst().superGroups().getFirst();
    assertEquals(group.superGroupId().value(), roster.superGroup().id());
    assertTrue(roster.hasBanner());
    assertFalse(roster.hasAvatar());
    assertEquals(1, roster.members().size());
    assertEquals(user.value(), roster.members().getFirst().user().id());
    assertEquals("board", roster.members().getFirst().post().emailPrefix());
    settings.setDirectorySettings(
        key, new ApiKeyDirectorySettings(1, true, List.of(type, new SuperGroupType("spare"))));
    var all = withinQueries(1, info::groups);
    assertEquals(2, all.size());
    assertTrue(all.stream().anyMatch(t -> t.type().equals("spare") && t.superGroups().isEmpty()));
    assertEquals(
        1,
        all.stream()
            .flatMap(t -> t.superGroups().stream())
            .findFirst()
            .orElseThrow()
            .members()
            .size());
    keys.delete(key);
    assertTrue(info.groups().isEmpty());
  }

  @Test
  void apiDirectoryEnforcesScopesTypeFiltersAndOptionalActiveFlag() {
    var api = context.getBean(ApiDirectory.class);
    var unrestricted = createKey(ApiKeyScopeBundle.CLIENT_DEFAULT_SCOPES, false);
    actor = new Api(unrestricted, ApiKeyScopeBundle.CLIENT_DEFAULT_SCOPES);
    assertEquals(1, api.superGroups(null).size());
    assertEquals(1, api.groups(null, null, null).size());
    assertEquals(1, api.groups(null, null, true).size());
    assertTrue(api.groups(null, null, false).isEmpty());
    assertThrows(
        AccessGuard.AccessDeniedException.class, () -> api.groupMembers(group.id().value()));

    var membersOnly = createKey(Set.of(ApiKeyScope.MEMBERSHIPS_READ), false);
    actor = new Api(membersOnly, Set.of(ApiKeyScope.MEMBERSHIPS_READ));
    assertThrows(
        AccessGuard.AccessDeniedException.class, () -> api.groupMembers(group.id().value()));
    assertThrows(
        AccessGuard.AccessDeniedException.class,
        () -> api.superGroupMembers(group.superGroupId().value(), null));
    assertEquals(1, api.userGroups(user.value(), null).orElseThrow().size());

    var full =
        createKey(
            Set.of(
                ApiKeyScope.SUPER_GROUPS_READ,
                ApiKeyScope.GROUPS_READ,
                ApiKeyScope.MEMBERSHIPS_READ,
                ApiKeyScope.DIRECTORY_READ),
            false);
    actor =
        new Api(
            full,
            Set.of(
                ApiKeyScope.SUPER_GROUPS_READ,
                ApiKeyScope.GROUPS_READ,
                ApiKeyScope.MEMBERSHIPS_READ,
                ApiKeyScope.DIRECTORY_READ));
    assertEquals(1, api.users(null).size());
    assertTrue(api.user(user.value()).isPresent());
    assertTrue(api.user(hidden.value()).isEmpty());
    assertEquals(1, api.groupMembers(group.id().value()).orElseThrow().size());
    var tree = api.superGroupTree(null, null);
    assertEquals(1, tree.size());
    assertTrue(tree.getFirst().groups().getFirst().active());
    assertEquals(1, tree.getFirst().groups().getFirst().members().size());
  }

  private Viewer viewer(boolean admin) {
    return new Viewer(seededAccount().id(), admin);
  }

  private InfoDirectory directory() {
    return new InfoDirectory(new AccessGuard(() -> actor, null), new JdbcInfoQueries(db));
  }

  @Test
  void anonymousUsersOrdinaryMembersAndUnrelatedKeysCannotReadTheBlob() {
    var info = directory();
    actor = null;
    assertThrows(AccessGuard.AccessDeniedException.class, info::groups);
    actor = viewer(false);
    assertThrows(AccessGuard.AccessDeniedException.class, info::groups);
    actor = viewer(true);
    assertThrows(AccessGuard.AccessDeniedException.class, info::groups);
    for (var scopes :
        List.of(
            ApiKeyScopeBundle.CLIENT_DEFAULT_SCOPES,
            ApiKeyScopeBundle.ACCOUNT_SCAFFOLD.scopes(),
            ApiKeyScopeBundle.ALLOW_LIST.scopes())) {
      actor = new Api(ApiKeyId.generate(), scopes);
      assertThrows(AccessGuard.AccessDeniedException.class, info::groups);
    }
  }

  @Test
  void accountSyncIncludesOnlyAuthorizedTypesAndKeepsEmptyTerms() throws Exception {
    var query = new JdbcAccountScaffold(db);
    var key = createKey(ApiKeyScopeBundle.ACCOUNT_SCAFFOLD.scopes(), false);
    assertTrue(query.superGroups(key).isEmpty());
    assertTrue(withinQueries(1, () -> query.managedUsers(key)).isEmpty());
    var managed = new ApiKeyProvisionSettings.Row(type, true);
    settings.setProvisionSettings(key, new ApiKeyProvisionSettings(0, List.of(managed)));

    var parent = withinQueries(1, () -> query.superGroups(key)).getFirst();
    assertTrue(parent.useManagedAccount());
    assertEquals("digit", parent.name());
    assertEquals("digit-25", parent.groups().getFirst().name());
    assertTrue(parent.groups().getFirst().members().isEmpty());
    assertTrue(withinQueries(1, () -> query.managedUsers(key)).isEmpty());

    db.update("INSERT INTO g_gdpr_trained(user_id,created_at) VALUES(?,now())", hidden.value());
    groups.save(
        group.withGroupMembers(
            List.of(member(hidden, post), member(hidden, addPost(2)), member(user, post))));
    var assignments = query.superGroups(key).getFirst().groups().getFirst().members();
    assertEquals(2, assignments.size());
    assertEquals(post.id().value(), assignments.getFirst().post().postId());
    assertEquals("bruno@example.org", assignments.getFirst().user().email());
    assertEquals(List.of(assignments.getFirst().user()), query.managedUsers(key));
    var provUsers = query.provisionUsers(key);
    assertEquals(1, provUsers.size());
    assertTrue(provUsers.getFirst().locked());

    var unmanaged = new ApiKeyProvisionSettings.Row(type, false);
    settings.setProvisionSettings(key, new ApiKeyProvisionSettings(1, List.of(unmanaged)));
    assertTrue(withinQueries(1, () -> query.managedUsers(key)).isEmpty());
    var full = query.superGroups(key).getFirst();
    assertFalse(full.useManagedAccount());
    assertEquals(3, full.groups().getFirst().members().size());

    keys.delete(key);
    assertTrue(query.superGroups(key).isEmpty());
    assertTrue(withinQueries(1, () -> query.managedUsers(key)).isEmpty());
  }

  @Test
  void infoKeyNeverGrantsAccessToAccountSync() {
    var query = new JdbcAccountScaffold(db);
    var key = createKey(ApiKeyScopeBundle.INFO.scopes(), true);
    settings.setDirectorySettings(key, new ApiKeyDirectorySettings(0, true, List.of(type)));
    assertTrue(query.superGroups(key).isEmpty());
    assertTrue(withinQueries(1, () -> query.managedUsers(key)).isEmpty());
  }
}
