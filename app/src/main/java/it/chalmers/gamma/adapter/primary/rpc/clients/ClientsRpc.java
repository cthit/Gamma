package it.chalmers.gamma.adapter.primary.rpc.clients;

import it.chalmers.gamma.adapter.primary.rpc.FieldErrors;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.adapter.primary.web.MailtoLink;
import it.chalmers.gamma.app.apikey.ApiKeyFacade;
import it.chalmers.gamma.app.client.ClientApprovalFacade;
import it.chalmers.gamma.app.client.ClientAuthorityFacade;
import it.chalmers.gamma.app.client.ClientFacade;
import it.chalmers.gamma.app.client.domain.ClientRedirectUrl.ClientRedirectUrlValidator;
import it.chalmers.gamma.app.client.domain.authority.AuthorityName.AuthorityNameValidator;
import it.chalmers.gamma.app.client.domain.authority.ClientAuthorityRepository;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.common.TextValue.TextValueValidator;
import it.chalmers.gamma.app.directory.PostSummary;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.app.post.PostFacade;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade;
import it.chalmers.gamma.app.user.AdminProfile;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.UserProfiles;
import it.chalmers.gamma.app.validation.SuccessfulValidation;
import it.chalmers.gamma.app.validation.ValidationHelper;
import it.chalmers.gamma.app.validation.Validator;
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
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class ClientsRpc implements ClientsServiceRpc {

  static final String CLIENT_NOT_FOUND = "This client was not found.";
  static final String AUTHORITY_NOT_FOUND = "This authority was not found.";

  private final ClientFacade clientFacade;
  private final ClientAuthorityFacade clientAuthorityFacade;
  private final ClientApprovalFacade clientApprovalFacade;
  private final SuperGroupFacade superGroupFacade;
  private final PostFacade postFacade;
  private final UserProfiles profiles;

  public ClientsRpc(
      ClientFacade clientFacade,
      ClientAuthorityFacade clientAuthorityFacade,
      ClientApprovalFacade clientApprovalFacade,
      SuperGroupFacade superGroupFacade,
      PostFacade postFacade,
      UserProfiles profiles) {
    this.clientFacade = clientFacade;
    this.clientAuthorityFacade = clientAuthorityFacade;
    this.clientApprovalFacade = clientApprovalFacade;
    this.superGroupFacade = superGroupFacade;
    this.postFacade = postFacade;
    this.profiles = profiles;
  }

  @Override
  public ListOfficialClientsResponse listOfficialClients(ListOfficialClientsRequest request) {
    return ListOfficialClientsResponse.newBuilder()
        .addAllClients(
            this.clientFacade.getAll().stream()
                .filter(client -> client.owner() instanceof ClientFacade.ClientDTO.OfficialOwner)
                .map(ClientsRpc::summary)
                .toList())
        .build();
  }

  @Override
  public ListUserClientsResponse listUserClients(ListUserClientsRequest request) {
    ListUserClientsResponse.Builder response = ListUserClientsResponse.newBuilder();
    for (ClientFacade.ClientDTO client : this.clientFacade.getAll()) {
      if (client.owner() instanceof ClientFacade.ClientDTO.UserOwner(PublicProfile owner)) {
        String email = emailOf(owner.id());
        response.addClients(
            UserOwnedClient.newBuilder()
                .setClient(summary(client))
                .setOwnerId(owner.id().toString())
                .setOwnerFullName(owner.fullName())
                .setOwnerEmail(email)
                .setOwnerMailto(email.isEmpty() ? "" : MailtoLink.href(email)));
      }
    }
    return response.build();
  }

  @Override
  public ListMyClientsResponse listMyClients(ListMyClientsRequest request) {
    return ListMyClientsResponse.newBuilder()
        .addAllClients(
            this.clientFacade.getAllMyClients().stream().map(ClientsRpc::summary).toList())
        .build();
  }

  @Override
  public GetClientResponse getClient(GetClientRequest request) {
    ClientFacade.ClientDTO client = requireClient(request.getId());
    UUID uid = client.clientUid();

    ClientDetails.Builder details =
        ClientDetails.newBuilder()
            .setId(uid.toString())
            .setClientId(client.clientId())
            .setPrettyName(client.prettyName())
            .setSvDescription(nullToEmpty(client.svDescription()))
            .setEnDescription(nullToEmpty(client.enDescription()))
            .setRedirectUrl(client.webServerRedirectUrl());

    if (client.restriction() != null) {
      client
          .restriction()
          .superGroups()
          .forEach(superGroup -> details.addRestrictions(superGroup(superGroup)));
    }

    if (client.owner() instanceof ClientFacade.ClientDTO.UserOwner(PublicProfile owner)) {
      if (owner.id().equals(currentUserId())) {
        details.setOwnedByMe(true);
      } else {
        String email = emailOf(owner.id());
        details.setOwner(
            ClientOwner.newBuilder()
                .setUserId(owner.id().toString())
                .setNick(owner.nick())
                .setEmail(email)
                .setMailto(email.isEmpty() ? "" : MailtoLink.href(email)));
      }
    }

    client.apiKey().ifPresent(apiKey -> details.setApiKey(apiKeyDetails(apiKey)));

    for (ClientAuthorityFacade.ClientAuthorityDTO authority :
        this.clientAuthorityFacade.getAll(uid)) {
      details.addAuthorities(authority(authority));
    }

    this.clientApprovalFacade.getApprovalsForClient(uid).stream()
        .sorted(Comparator.comparing(user -> user.nick().toLowerCase(Locale.ROOT)))
        .forEach(user -> details.addApprovals(user(user)));

    return GetClientResponse.newBuilder().setClient(details).build();
  }

  @Override
  public GetClientFormOptionsResponse getClientFormOptions(GetClientFormOptionsRequest request) {
    return GetClientFormOptionsResponse.newBuilder()
        .addAllSuperGroups(
            this.superGroupFacade.getAll().stream()
                .sorted(
                    Comparator.comparing(
                        superGroup -> superGroup.prettyName().toLowerCase(Locale.ROOT)))
                .map(ClientsRpc::superGroup)
                .toList())
        .addAllPosts(
            this.postFacade.getAll().stream()
                .sorted(Comparator.comparing(post -> post.enName().toLowerCase(Locale.ROOT)))
                .map(ClientsRpc::post)
                .toList())
        .build();
  }

  @Override
  public CreateOfficialClientResponse createOfficialClient(CreateOfficialClientRequest request) {
    FieldErrors errors =
        validateClient(
            request.getPrettyName(),
            request.getSvDescription(),
            request.getEnDescription(),
            request.getRedirectUrl());
    List<UUID> restrictions = new ArrayList<>();
    for (String superGroupId : request.getRestrictionsList()) {
      Optional<UUID> id = Ids.parse(superGroupId).filter(this::superGroupExists);
      if (id.isEmpty()) {
        errors.add("restrictions", "A super group to restrict the client to was not found.");
        break;
      }
      if (!restrictions.contains(id.get())) {
        restrictions.add(id.get());
      }
    }
    errors.throwIfAny();

    ClientFacade.CreatedClientDTO created =
        this.clientFacade.createOfficialClient(
            new ClientFacade.NewClient(
                request.getRedirectUrl(),
                request.getPrettyName(),
                request.getSvDescription(),
                request.getEnDescription(),
                request.getGenerateApiKey(),
                request.getEmailScope(),
                new ClientFacade.NewClientRestrictions(restrictions)));

    return CreateOfficialClientResponse.newBuilder()
        .setId(created.client().clientUid().toString())
        .setCredentials(credentials(created))
        .build();
  }

  @Override
  public CreateMyClientResponse createMyClient(CreateMyClientRequest request) {
    validateClient(
            request.getPrettyName(),
            request.getSvDescription(),
            request.getEnDescription(),
            request.getRedirectUrl())
        .throwIfAny();

    ClientFacade.CreatedClientDTO created =
        this.clientFacade.createUserClient(
            new ClientFacade.NewClient(
                request.getRedirectUrl(),
                request.getPrettyName(),
                request.getSvDescription(),
                request.getEnDescription(),
                request.getGenerateApiKey(),
                request.getEmailScope(),
                null));

    return CreateMyClientResponse.newBuilder()
        .setId(created.client().clientUid().toString())
        .setCredentials(credentials(created))
        .build();
  }

  @Override
  public ResetClientSecretResponse resetClientSecret(ResetClientSecretRequest request) {
    UUID uid = requireClient(request.getId()).clientUid();
    return ResetClientSecretResponse.newBuilder()
        .setClientSecret(this.clientFacade.resetClientSecret(uid))
        .build();
  }

  @Override
  public DeleteClientResponse deleteClient(DeleteClientRequest request) {
    UUID uid =
        Ids.parse(request.getId()).orElseThrow(() -> RpcException.notFound(CLIENT_NOT_FOUND));
    try {
      this.clientFacade.delete(uid);
    } catch (ClientFacade.ClientNotFoundException e) {
      throw RpcException.notFound(CLIENT_NOT_FOUND);
    }
    return DeleteClientResponse.getDefaultInstance();
  }

  @Override
  public CreateClientAuthorityResponse createClientAuthority(CreateClientAuthorityRequest request) {
    UUID uid = requireClient(request.getClient()).clientUid();
    String name = request.getName();
    new FieldErrors().check("name", new AuthorityNameValidator(), name).throwIfAny();
    ClientAuthorityFacade.AuthorityMembers members = members(request.getMembers());

    try {
      this.clientAuthorityFacade.create(uid, name, members);
    } catch (ClientAuthorityRepository.ClientAuthorityAlreadyExistsException e) {
      throw RpcException.invalidField(
          "name", "An authority with the name '" + name + "' already exists for this client");
    } catch (ClientAuthorityFacade.MemberNotFoundException e) {
      throw memberNotFound(e);
    }

    return CreateClientAuthorityResponse.getDefaultInstance();
  }

  @Override
  public SetClientAuthorityMembersResponse setClientAuthorityMembers(
      SetClientAuthorityMembersRequest request) {
    UUID uid = requireClient(request.getClient()).clientUid();
    String name = requireAuthorityName(request.getName());
    ClientAuthorityFacade.AuthorityMembers loaded = members(request.getLoadedMembers());
    ClientAuthorityFacade.AuthorityMembers members = members(request.getMembers());
    try {
      this.clientAuthorityFacade.setMembers(uid, name, loaded, members);
    } catch (ClientAuthorityFacade.ClientAuthorityNotFoundException e) {
      throw RpcException.notFound(AUTHORITY_NOT_FOUND);
    } catch (ClientAuthorityFacade.MemberNotFoundException e) {
      throw memberNotFound(e);
    } catch (StaleDomainObjectException e) {
      throw RpcException.aborted(AUTHORITY_CHANGED_MEANWHILE);
    }
    return SetClientAuthorityMembersResponse.getDefaultInstance();
  }

  static final String AUTHORITY_CHANGED_MEANWHILE =
      "Someone else changed who has this authority since you started editing it, so nothing was"
          + " saved. Reload the page to see who has it now, then make your changes again.";

  @Override
  public DeleteClientAuthorityResponse deleteClientAuthority(DeleteClientAuthorityRequest request) {
    UUID uid = requireClient(request.getClient()).clientUid();
    String name = requireAuthorityName(request.getName());
    try {
      this.clientAuthorityFacade.delete(uid, name);
    } catch (ClientAuthorityFacade.ClientAuthorityNotFoundException e) {
      throw RpcException.notFound(AUTHORITY_NOT_FOUND);
    }
    return DeleteClientAuthorityResponse.getDefaultInstance();
  }

  private ClientFacade.ClientDTO requireClient(String id) {
    UUID uid = Ids.parse(id).orElseThrow(() -> RpcException.notFound(CLIENT_NOT_FOUND));
    return this.clientFacade.get(uid).orElseThrow(() -> RpcException.notFound(CLIENT_NOT_FOUND));
  }

  private static String requireAuthorityName(String name) {
    if (!(new AuthorityNameValidator().validate(name) instanceof SuccessfulValidation)) {
      throw RpcException.notFound(AUTHORITY_NOT_FOUND);
    }
    return name;
  }

  private static RpcException memberNotFound(ClientAuthorityFacade.MemberNotFoundException e) {
    return RpcException.invalidField(
        "members",
        switch (e) {
          case ClientAuthorityFacade.SuperGroupNotFoundException _ ->
              "A super group was not found.";
          case ClientAuthorityFacade.PostNotFoundException _ -> "A post was not found.";
          case ClientAuthorityFacade.UserNotFoundException _ -> "A user was not found.";
        });
  }

  private static ClientAuthorityFacade.AuthorityMembers members(ClientAuthorityMembers members) {
    List<UUID> superGroups =
        members.getSuperGroupIdsList().stream().map(ClientsRpc::memberId).toList();
    List<ClientAuthorityFacade.SuperGroupPostIds> superGroupPosts =
        members.getSuperGroupPostsList().stream()
            .map(superGroupPost ->
                new ClientAuthorityFacade.SuperGroupPostIds(
                    memberId(superGroupPost.getSuperGroupId()),
                    memberId(superGroupPost.getPostId())))
            .toList();
    List<UUID> users = members.getUserIdsList().stream().map(ClientsRpc::memberId).toList();
    return new ClientAuthorityFacade.AuthorityMembers(superGroups, superGroupPosts, users);
  }

  private static UUID memberId(String id) {
    return Ids.parse(id)
        .orElseThrow(() -> RpcException.invalidField("members", "Choose who has the authority."));
  }

  private static final Validator<String> REDIRECT_URL =
      ValidationHelper.withValidators(
          new ClientRedirectUrlValidator(),
          url -> ValidationHelper.result(url.length() <= 256, "Must be at most 256 characters"),
          url -> ValidationHelper.result(url.indexOf('#') < 0, "Cannot contain a fragment (#)"),
          url -> ValidationHelper.result(isUri(url), "Must be a valid URL"));

  private static boolean isUri(String url) {
    try {
      new URI(url);
      return true;
    } catch (URISyntaxException e) {
      return false;
    }
  }

  private static FieldErrors validateClient(
      String prettyName, String svDescription, String enDescription, String redirectUrl) {
    return new FieldErrors()
        .check("prettyName", CredentialNames.VALIDATOR, prettyName)
        .check("svDescription", new TextValueValidator(), svDescription)
        .check("enDescription", new TextValueValidator(), enDescription)
        .check("redirectUrl", REDIRECT_URL, redirectUrl);
  }

  private boolean superGroupExists(UUID id) {
    return this.superGroupFacade.getAll().stream()
        .anyMatch(superGroup -> superGroup.id().equals(id));
  }

  private String emailOf(UUID userId) {
    return this.profiles
        .getExtendedAsAdmin(userId)
        .map(AdminProfile::email)
        .map(ClientsRpc::nullToEmpty)
        .orElse("");
  }

  private static UUID currentUserId() {
    if (AuthenticationExtractor.getAuthentication() instanceof UserAuthentication user) {
      return user.userId().value();
    }
    return null;
  }

  private static ClientCredentials credentials(ClientFacade.CreatedClientDTO created) {
    ClientCredentials.Builder credentials =
        ClientCredentials.newBuilder().setClientSecret(created.clientSecret());
    if (created.apiKeyToken() != null) {
      created
          .client()
          .apiKey()
          .ifPresent(apiKey ->
              credentials.setApiKey(
                  ApiKeyCredentials.newBuilder()
                      .setApiKeyId(apiKey.id().toString())
                      .setToken(created.apiKeyToken())));
    }
    return credentials.build();
  }

  private static ClientSummary summary(ClientFacade.ClientDTO client) {
    return ClientSummary.newBuilder()
        .setId(client.clientUid().toString())
        .setClientId(client.clientId())
        .setPrettyName(client.prettyName())
        .build();
  }

  static ApiKeyDetails apiKeyDetails(ApiKeyFacade.ApiKeyDTO apiKey) {
    return ApiKeyDetails.newBuilder()
        .setId(apiKey.id().toString())
        .setPrettyName(apiKey.prettyName())
        .setKeyType(apiKey.keyType())
        .setSvDescription(nullToEmpty(apiKey.svDescription()))
        .setEnDescription(nullToEmpty(apiKey.enDescription()))
        .build();
  }

  private static ClientAuthority authority(ClientAuthorityFacade.ClientAuthorityDTO authority) {
    return ClientAuthority.newBuilder()
        .setName(authority.authorityName())
        .addAllSuperGroups(authority.superGroups().stream().map(ClientsRpc::superGroup).toList())
        .addAllSuperGroupPosts(
            authority.superGroupPosts().stream()
                .map(superGroupPost ->
                    ClientSuperGroupPost.newBuilder()
                        .setSuperGroup(superGroup(superGroupPost.superGroup()))
                        .setPost(post(superGroupPost.post()))
                        .build())
                .toList())
        .addAllUsers(authority.users().stream().map(ClientsRpc::user).toList())
        .build();
  }

  private static ClientSuperGroup superGroup(SuperGroupSummary superGroup) {
    return ClientSuperGroup.newBuilder()
        .setId(superGroup.id().toString())
        .setPrettyName(superGroup.prettyName())
        .build();
  }

  private static ClientPost post(PostSummary post) {
    return ClientPost.newBuilder().setId(post.id().toString()).setEnName(post.enName()).build();
  }

  private static ClientUser user(PublicProfile user) {
    return ClientUser.newBuilder()
        .setId(user.id().toString())
        .setNick(user.nick())
        .setFullName(user.fullName())
        .build();
  }

  private static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }
}
