package it.chalmers.gamma.app.client;

import static it.chalmers.gamma.app.authentication.AccessGuard.*;

import it.chalmers.gamma.app.apikey.ApiKeyFacade;
import it.chalmers.gamma.app.apikey.domain.ApiKey;
import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.ApiKeyScopeBundle;
import it.chalmers.gamma.app.apikey.domain.ApiKeyToken;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.client.domain.*;
import it.chalmers.gamma.app.client.domain.restriction.ClientRestriction;
import it.chalmers.gamma.app.client.domain.restriction.ClientRestrictionId;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.directory.DirectoryReferences;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.PublicProfiles;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClientFacade {

  private final AccessGuard accessGuard;
  private final ClientRepository clientRepository;
  private final DirectoryReferences directory;
  private final PublicProfiles profiles;
  private final PasswordEncoder passwordEncoder;

  public ClientFacade(
      AccessGuard accessGuard,
      ClientRepository clientRepository,
      DirectoryReferences directory,
      PublicProfiles profiles,
      PasswordEncoder passwordEncoder) {
    this.accessGuard = accessGuard;
    this.clientRepository = clientRepository;
    this.directory = directory;
    this.profiles = profiles;
    this.passwordEncoder = passwordEncoder;
  }

  @Transactional
  public CreatedClientDTO createOfficialClient(NewClient newClient) {
    this.accessGuard.require(isAdmin());

    return this.create(newClient, new ClientOwnerOfficial());
  }

  @Transactional
  public CreatedClientDTO createUserClient(NewClient newClient) {
    var user = accessGuard.requireUser().userId();

    if (newClient.restrictions != null) {
      throw new IllegalArgumentException("user client cannot have restrictions");
    }

    return this.create(newClient, new ClientUserOwner(user));
  }

  private CreatedClientDTO create(NewClient newClient, ClientOwner clientOwner) {
    ClientSecret.GeneratedClientSecret generatedClientSecret =
        ClientSecret.generate(passwordEncoder::encode);
    ApiKey apiKey = null;
    ApiKeyToken.GeneratedApiKeyToken generatedApiKeyToken = null;

    if (newClient.generateApiKey) {
      generatedApiKeyToken = ApiKeyToken.generate(passwordEncoder::encode);

      apiKey =
          new ApiKey(
              ApiKeyId.generate(),
              new PrettyName(newClient.prettyName),
              new Text(
                  "Api nyckel för klienten: " + newClient.prettyName,
                  "Api key for client: " + newClient.prettyName),
              ApiKeyScopeBundle.CLIENT_DEFAULT_SCOPES,
              false,
              generatedApiKeyToken.apiKeyToken());
    }

    List<Scope> scopes = new ArrayList<>();
    scopes.add(Scope.PROFILE);
    if (newClient.emailScope) {
      scopes.add(Scope.EMAIL);
    }

    ClientUid clientUid = ClientUid.generate();
    ClientId clientId = ClientId.generate();

    ClientRestriction restrictions = null;
    if (newClient.restrictions != null) {
      restrictions =
          new ClientRestriction(
              ClientRestrictionId.generate(),
              newClient.restrictions.superGroups.stream().map(SuperGroupId::new).toList());
    }

    Client client =
        new Client(
            clientUid,
            clientId,
            generatedClientSecret.clientSecret(),
            new ClientRedirectUrl(newClient.redirectUrl),
            new PrettyName(newClient.prettyName),
            new Text(newClient.svDescription, newClient.enDescription),
            scopes,
            apiKey,
            clientOwner,
            restrictions);

    var created = describe(List.of(client)).getFirst();
    this.clientRepository.create(client);

    return new CreatedClientDTO(
        created,
        generatedClientSecret.rawSecret(),
        generatedApiKeyToken == null ? null : generatedApiKeyToken.rawToken());
  }

  @Transactional
  public void delete(UUID clientUid) throws ClientFacade.ClientNotFoundException {
    ClientUid uid = new ClientUid(clientUid);

    this.accessGuard.requireEither(isAdmin(), ownerOfClient(uid));

    try {
      this.clientRepository.delete(uid);
    } catch (ClientRepository.ClientNotFoundException e) {
      throw new ClientFacade.ClientNotFoundException();
    }
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Optional<ClientDTO> get(UUID clientUid) {
    ClientUid uid = new ClientUid(clientUid);

    this.accessGuard.requireEither(isAdmin(), ownerOfClient(uid));

    return this.clientRepository.get(uid).map(client -> describe(List.of(client)).getFirst());
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public List<ClientDTO> getAll() {
    this.accessGuard.require(isAdmin());

    return describe(this.clientRepository.getAll());
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public List<UserClient> getUserClients() {
    this.accessGuard.require(isAdmin());

    var emails = this.clientRepository.getUserOwnerEmails();
    var clients = new ArrayList<UserClient>();
    for (ClientDTO client : describe(this.clientRepository.getAll())) {
      if (client.owner() instanceof ClientDTO.UserOwner(PublicProfile owner)) {
        clients.add(
            new UserClient(client, owner, emails.get(new ClientUid(client.clientUid())).value()));
      }
    }
    return clients;
  }

  public Optional<String> getOwnerEmail(UUID clientUid) {
    this.accessGuard.require(isAdmin());

    return this.clientRepository.getUserOwnerEmail(new ClientUid(clientUid)).map(Email::value);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public List<ClientDTO> getAllMyClients() {
    var user = accessGuard.requireUser().userId();

    return describe(this.clientRepository.getAllUserClients(user));
  }

  public String resetClientSecret(UUID clientUid) throws ClientFacade.ClientNotFoundException {
    ClientUid uid = new ClientUid(clientUid);

    this.accessGuard.requireEither(isAdmin(), ownerOfClient(uid));

    ClientSecret.GeneratedClientSecret generated = ClientSecret.generate(passwordEncoder::encode);
    try {
      this.clientRepository.rotateSecret(uid, generated.clientSecret());
    } catch (ClientRepository.ClientNotFoundException e) {
      throw new ClientFacade.ClientNotFoundException();
    }

    return generated.rawSecret();
  }

  public Optional<PublicProfile> getClientOwner(String clientId) {
    accessGuard.require(isSignedIn());

    Client client = this.clientRepository.get(new ClientId(clientId)).orElseThrow();

    if (client.owner() instanceof ClientUserOwner(UserId userId)) {
      return profiles.publicProfile(userId);
    }

    return Optional.empty();
  }

  public boolean isClientOwnerLocked(String clientId) {
    accessGuard.require(isSignedIn());

    Client client = this.clientRepository.get(new ClientId(clientId)).orElseThrow();

    return this.clientRepository.isUserOwnerLocked(client.clientUid());
  }

  public Optional<String> getClientOwnerEmail(String clientId) {
    accessGuard.require(isSignedIn());

    Client client = this.clientRepository.get(new ClientId(clientId)).orElseThrow();

    return this.clientRepository.getUserOwnerEmail(client.clientUid()).map(Email::value);
  }

  public record NewClientRestrictions(List<UUID> superGroups) {
    public NewClientRestrictions {
      superGroups = superGroups.stream().distinct().toList();
    }
  }

  public record NewClient(
      String redirectUrl,
      String prettyName,
      String svDescription,
      String enDescription,
      boolean generateApiKey,
      boolean emailScope,
      NewClientRestrictions restrictions) {}

  public record UserClient(ClientDTO client, PublicProfile owner, String ownerEmail) {}

  public record CreatedClientDTO(ClientDTO client, String clientSecret, String apiKeyToken) {}

  private List<ClientDTO> describe(List<Client> clients) {
    var groupIds = new HashSet<SuperGroupId>();
    var ownerIds = new HashSet<UserId>();
    for (Client client : clients) {
      client.restrictions().ifPresent(restriction -> groupIds.addAll(restriction.superGroups()));
      if (client.owner() instanceof ClientUserOwner(UserId id)) ownerIds.add(id);
    }
    var groups = directory.superGroups(groupIds);
    var owners = profiles.publicProfiles(ownerIds);
    if (!groups.keySet().containsAll(groupIds)) {
      throw new ClientRepository.SuperGroupNotFoundRuntimeException();
    }
    if (!owners.keySet().containsAll(ownerIds)) {
      throw new NoSuchElementException();
    }
    return clients.stream().map(client -> createDTO(client, groups, owners)).toList();
  }

  private static ClientDTO createDTO(
      Client client,
      Map<SuperGroupId, SuperGroupSummary> groups,
      Map<UserId, PublicProfile> owners) {
    return new ClientDTO(
        client.clientUid().value(),
        client.clientId().value(),
        client.clientRedirectUrl().value(),
        client.prettyName().value(),
        client.description().sv().value(),
        client.description().en().value(),
        client
            .clientApiKey()
            .map(key ->
                new ApiKeyFacade.ApiKeyDTO(
                    key.id().value(),
                    key.version(),
                    key.prettyName().value(),
                    key.description().sv().value(),
                    key.description().en().value(),
                    key.scopes().stream()
                        .sorted(java.util.Comparator.comparingInt(Enum::ordinal))
                        .map(it.chalmers.gamma.app.apikey.domain.ApiKeyScope::value)
                        .toList(),
                    key.restrictSuperGroupTypes(),
                    client.owner() instanceof ClientOwnerOfficial)),
        client
            .restrictions()
            .map(clientRestriction ->
                new ClientDTO.ClientRestrictionDTO(
                    clientRestriction.superGroups().stream().map(groups::get).toList()))
            .orElse(null),
        convert(client.owner(), owners));
  }

  private static ClientDTO.Owner convert(
      ClientOwner clientOwner, Map<UserId, PublicProfile> owners) {
    return switch (clientOwner) {
      case ClientOwnerOfficial() -> new ClientDTO.OfficialOwner();
      case ClientUserOwner(UserId userId) -> new ClientDTO.UserOwner(owners.get(userId));
    };
  }

  public record ClientDTO(
      UUID clientUid,
      String clientId,
      String webServerRedirectUrl,
      String prettyName,
      String svDescription,
      String enDescription,
      Optional<ApiKeyFacade.ApiKeyDTO> apiKey,
      ClientRestrictionDTO restriction,
      Owner owner) {

    public record ClientRestrictionDTO(List<SuperGroupSummary> superGroups) {}

    public sealed interface Owner permits OfficialOwner, UserOwner {}

    public record OfficialOwner() implements Owner {}

    public record UserOwner(PublicProfile user) implements Owner {}
  }

  public static class ClientNotFoundException extends Exception {}
}
