package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.groups.DirectoryReferences;
import it.chalmers.gamma.groups.Post;
import it.chalmers.gamma.groups.PostId;
import it.chalmers.gamma.groups.Posts;
import it.chalmers.gamma.groups.SuperGroupFacade;
import it.chalmers.gamma.groups.SuperGroupId;
import it.chalmers.gamma.groups.SuperGroupSummary;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.FieldErrors;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Rule;
import it.chalmers.gamma.platform.Text;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.MailtoLink;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.ApiKeyCredentials;
import it.chalmers.gamma.rpc.v1.ApiKeyDetails;
import it.chalmers.gamma.rpc.v1.ClientAuthority;
import it.chalmers.gamma.rpc.v1.ClientAuthorityMembers;
import it.chalmers.gamma.rpc.v1.ClientCredentials;
import it.chalmers.gamma.rpc.v1.ClientDetails;
import it.chalmers.gamma.rpc.v1.ClientOwner;
import it.chalmers.gamma.rpc.v1.ClientPost;
import it.chalmers.gamma.rpc.v1.ClientSummary;
import it.chalmers.gamma.rpc.v1.ClientSuperGroup;
import it.chalmers.gamma.rpc.v1.ClientSuperGroupPost;
import it.chalmers.gamma.rpc.v1.ClientUser;
import it.chalmers.gamma.rpc.v1.ClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.CreateClientAuthorityRequest;
import it.chalmers.gamma.rpc.v1.CreateClientAuthorityResponse;
import it.chalmers.gamma.rpc.v1.CreateMyClientRequest;
import it.chalmers.gamma.rpc.v1.CreateMyClientResponse;
import it.chalmers.gamma.rpc.v1.CreateOfficialClientRequest;
import it.chalmers.gamma.rpc.v1.CreateOfficialClientResponse;
import it.chalmers.gamma.rpc.v1.DeleteClientAuthorityRequest;
import it.chalmers.gamma.rpc.v1.DeleteClientAuthorityResponse;
import it.chalmers.gamma.rpc.v1.DeleteClientRequest;
import it.chalmers.gamma.rpc.v1.DeleteClientResponse;
import it.chalmers.gamma.rpc.v1.GetClientFormOptionsRequest;
import it.chalmers.gamma.rpc.v1.GetClientFormOptionsResponse;
import it.chalmers.gamma.rpc.v1.GetClientRequest;
import it.chalmers.gamma.rpc.v1.GetClientResponse;
import it.chalmers.gamma.rpc.v1.ListMyClientsRequest;
import it.chalmers.gamma.rpc.v1.ListMyClientsResponse;
import it.chalmers.gamma.rpc.v1.ListOfficialClientsRequest;
import it.chalmers.gamma.rpc.v1.ListOfficialClientsResponse;
import it.chalmers.gamma.rpc.v1.ListUserClientsRequest;
import it.chalmers.gamma.rpc.v1.ListUserClientsResponse;
import it.chalmers.gamma.rpc.v1.ResetClientSecretRequest;
import it.chalmers.gamma.rpc.v1.ResetClientSecretResponse;
import it.chalmers.gamma.rpc.v1.SetClientAuthorityMembersRequest;
import it.chalmers.gamma.rpc.v1.SetClientAuthorityMembersResponse;
import it.chalmers.gamma.rpc.v1.UserOwnedClient;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class ClientsRpc implements ClientsServiceRpc {
  private final Clients clients;
  private final Authorities authorities;
  private final Approvals approvals;
  private final ApiKeyFacade apiKeys;
  private final SuperGroupFacade superGroups;
  private final DirectoryReferences directory;
  private final Posts posts;

  ClientsRpc(
      Clients clients,
      Authorities authorities,
      Approvals approvals,
      ApiKeyFacade apiKeys,
      SuperGroupFacade superGroups,
      DirectoryReferences directory,
      Posts posts) {
    this.clients = clients;
    this.authorities = authorities;
    this.approvals = approvals;
    this.apiKeys = apiKeys;
    this.superGroups = superGroups;
    this.directory = directory;
    this.posts = posts;
  }

  @Override
  @Allow(Who.ADMIN)
  public ListOfficialClientsResponse listOfficialClients(ListOfficialClientsRequest request) {
    return ListOfficialClientsResponse.newBuilder()
        .addAllClients(this.clients.official().stream().map(ClientsRpc::summary).toList())
        .build();
  }

  @Override
  @Allow(Who.ADMIN)
  public ListUserClientsResponse listUserClients(ListUserClientsRequest request) {
    var response = ListUserClientsResponse.newBuilder();
    for (var owned : this.clients.ownedByUsers()) {
      var owner = owned.owner();
      response.addClients(
          UserOwnedClient.newBuilder()
              .setClient(summary(owned.client()))
              .setOwnerId(owner.id().value().toString())
              .setOwnerFullName(owner.fullName())
              .setOwnerEmail(owner.email())
              .setOwnerMailto(MailtoLink.href(owner.email())));
    }
    return response.build();
  }

  @Override
  @Allow(Who.MEMBER)
  public ListMyClientsResponse listMyClients(ListMyClientsRequest request) {
    return ListMyClientsResponse.newBuilder()
        .addAllClients(this.clients.mine().stream().map(ClientsRpc::summary).toList())
        .build();
  }

  private static ClientSummary summary(Client client) {
    return ClientSummary.newBuilder()
        .setId(client.uid().value().toString())
        .setClientId(client.clientId())
        .setPrettyName(client.name())
        .build();
  }

  @Override
  @Allow(Who.MEMBER)
  public GetClientResponse getClient(GetClientRequest request) {
    var client = clientToManage(request.getId());
    var details =
        ClientDetails.newBuilder()
            .setId(client.uid().value().toString())
            .setClientId(client.clientId())
            .setPrettyName(client.name())
            .setSvDescription(client.description().sv())
            .setEnDescription(client.description().en())
            .setRedirectUrl(client.redirectUrl());

    var superGroups = this.directory.superGroups(new HashSet<>(client.restrictedTo()));
    for (var id : client.restrictedTo()) details.addRestrictions(superGroup(superGroups.get(id)));

    if (!client.isOfficial() && Caller.isMe(client.owner())) {
      details.setOwnedByMe(true);
    } else {
      this.clients.owner(client.uid()).ifPresent(owner -> details.setOwner(owner(owner)));
    }

    if (client.apiKey() != null) {
      this.apiKeys
          .getById(client.apiKey().value())
          .ifPresent(apiKey -> details.setApiKey(apiKeyDetails(apiKey)));
    }
    for (var authority : this.authorities.list(client.uid())) {
      details.addAuthorities(authority(authority));
    }
    this.approvals.people(client.uid()).stream()
        .sorted(Comparator.comparing(person -> person.nick().toLowerCase(Locale.ROOT)))
        .forEach(person -> details.addApprovals(user(person)));

    return GetClientResponse.newBuilder().setClient(details).build();
  }

  /** Comes before the checks of a form, so that others learn nothing about the client. */
  private Client clientToManage(String id) {
    return this.clients.getToManage(Client.id(id));
  }

  private static ClientOwner owner(OwnerContact owner) {
    return ClientOwner.newBuilder()
        .setUserId(owner.id().value().toString())
        .setNick(owner.nick())
        .setEmail(owner.email())
        .setMailto(MailtoLink.href(owner.email()))
        .build();
  }

  static ApiKeyDetails apiKeyDetails(ApiKeyFacade.ApiKeyDTO apiKey) {
    return ApiKeyDetails.newBuilder()
        .setId(apiKey.id().toString())
        .setPrettyName(apiKey.prettyName())
        .setKeyType(apiKey.keyType())
        .setSvDescription(apiKey.svDescription())
        .setEnDescription(apiKey.enDescription())
        .build();
  }

  private static ClientAuthority authority(Authority authority) {
    return ClientAuthority.newBuilder()
        .setName(authority.name())
        .addAllSuperGroups(authority.superGroups().stream().map(ClientsRpc::superGroup).toList())
        .addAllSuperGroupPosts(
            authority.posts().stream()
                .map(pair ->
                    ClientSuperGroupPost.newBuilder()
                        .setSuperGroup(superGroup(pair.superGroup()))
                        .setPost(post(pair.post()))
                        .build())
                .toList())
        .addAllUsers(authority.people().stream().map(ClientsRpc::user).toList())
        .build();
  }

  private static ClientSuperGroup superGroup(SuperGroupSummary superGroup) {
    return ClientSuperGroup.newBuilder()
        .setId(superGroup.id().toString())
        .setPrettyName(superGroup.prettyName())
        .build();
  }

  private static ClientPost post(Post post) {
    return ClientPost.newBuilder().setId(post.id().toString()).setEnName(post.enName()).build();
  }

  private static ClientUser user(PublicProfile person) {
    return ClientUser.newBuilder()
        .setId(person.id().toString())
        .setNick(person.nick())
        .setFullName(person.fullName())
        .build();
  }

  @Override
  @Allow(Who.MEMBER)
  public GetClientFormOptionsResponse getClientFormOptions(GetClientFormOptionsRequest request) {
    return GetClientFormOptionsResponse.newBuilder()
        .addAllSuperGroups(
            this.superGroups.getAll().stream()
                .sorted(
                    Comparator.comparing(
                        superGroup -> superGroup.prettyName().toLowerCase(Locale.ROOT)))
                .map(ClientsRpc::superGroup)
                .toList())
        .addAllPosts(
            this.posts.list().stream()
                .sorted(Comparator.comparing(post -> post.enName().toLowerCase(Locale.ROOT)))
                .map(ClientsRpc::post)
                .toList())
        .build();
  }

  @Override
  @Allow(Who.ADMIN)
  public CreateOfficialClientResponse createOfficialClient(CreateOfficialClientRequest request) {
    var client =
        new Clients.NewClient(
            request.getPrettyName(),
            new Text(request.getSvDescription(), request.getEnDescription()),
            request.getRedirectUrl(),
            request.getEmailScope(),
            request.getGenerateApiKey());
    var errors = check(client);
    var restrictedTo = new LinkedHashSet<SuperGroupId>();
    for (String id : request.getRestrictionsList()) {
      Ids.parse(id)
          .map(SuperGroupId::new)
          .ifPresentOrElse(
              restrictedTo::add, () -> errors.add("restrictions", Clients.NO_SUCH_SUPER_GROUP));
    }
    errors.throwIfAny();

    var created = this.clients.createOfficial(client, restrictedTo);
    return CreateOfficialClientResponse.newBuilder()
        .setId(created.client().value().toString())
        .setCredentials(credentials(created))
        .build();
  }

  @Override
  @Allow(Who.MEMBER)
  public CreateMyClientResponse createMyClient(CreateMyClientRequest request) {
    var client =
        new Clients.NewClient(
            request.getPrettyName(),
            new Text(request.getSvDescription(), request.getEnDescription()),
            request.getRedirectUrl(),
            request.getEmailScope(),
            request.getGenerateApiKey());
    check(client).throwIfAny();

    var created = this.clients.createMine(client);
    return CreateMyClientResponse.newBuilder()
        .setId(created.client().value().toString())
        .setCredentials(credentials(created))
        .build();
  }

  private static FieldErrors check(Clients.NewClient client) {
    return new FieldErrors()
        .check("prettyName", CredentialNames.RULE, client.name())
        .check("svDescription", Rule.TEXT, client.description().sv())
        .check("enDescription", Rule.TEXT, client.description().en())
        .check("redirectUrl", Clients.REDIRECT_URL, client.redirectUrl());
  }

  private static ClientCredentials credentials(Clients.Created created) {
    var credentials = ClientCredentials.newBuilder().setClientSecret(created.secret());
    if (created.apiKey() != null) {
      credentials.setApiKey(
          ApiKeyCredentials.newBuilder()
              .setApiKeyId(created.apiKey().apiKey().id().toString())
              .setToken(created.apiKey().token()));
    }
    return credentials.build();
  }

  @Override
  @Allow(Who.MEMBER)
  public ResetClientSecretResponse resetClientSecret(ResetClientSecretRequest request) {
    return ResetClientSecretResponse.newBuilder()
        .setClientSecret(this.clients.resetSecret(Client.id(request.getId())))
        .build();
  }

  @Override
  @Allow(Who.MEMBER)
  public DeleteClientResponse deleteClient(DeleteClientRequest request) {
    this.clients.delete(Client.id(request.getId()));
    return DeleteClientResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.MEMBER)
  public CreateClientAuthorityResponse createClientAuthority(CreateClientAuthorityRequest request) {
    var client = clientToManage(request.getClient());
    new FieldErrors().check("name", Authorities.NAME, request.getName()).throwIfAny();
    this.authorities.create(client.uid(), request.getName(), members(request.getMembers()));
    return CreateClientAuthorityResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.MEMBER)
  public SetClientAuthorityMembersResponse setClientAuthorityMembers(
      SetClientAuthorityMembersRequest request) {
    var client = clientToManage(request.getClient());
    this.authorities.setMembers(
        client.uid(),
        request.getName(),
        members(request.getLoadedMembers()),
        members(request.getMembers()));
    return SetClientAuthorityMembersResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.MEMBER)
  public DeleteClientAuthorityResponse deleteClientAuthority(DeleteClientAuthorityRequest request) {
    var client = clientToManage(request.getClient());
    this.authorities.delete(client.uid(), request.getName());
    return DeleteClientAuthorityResponse.getDefaultInstance();
  }

  private static AuthorityMembers members(ClientAuthorityMembers members) {
    var superGroups = new HashSet<SuperGroupId>();
    for (var id : members.getSuperGroupIdsList()) superGroups.add(new SuperGroupId(memberId(id)));
    var posts = new HashSet<AuthorityMembers.PostIn>();
    for (var pair : members.getSuperGroupPostsList()) {
      posts.add(
          new AuthorityMembers.PostIn(
              new SuperGroupId(memberId(pair.getSuperGroupId())),
              new PostId(memberId(pair.getPostId()))));
    }
    var people = new HashSet<UserId>();
    for (var id : members.getUserIdsList()) people.add(new UserId(memberId(id)));
    return new AuthorityMembers(superGroups, posts, people);
  }

  private static UUID memberId(String text) {
    return Ids.parse(text)
        .orElseThrow(() -> Refusal.field("members", "Choose who has the authority."));
  }
}
