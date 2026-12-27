package it.chalmers.gamma.adapter.primary.rpc.clients;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.client.ClientAuthorityFacade;
import it.chalmers.gamma.app.client.ClientFacade;
import it.chalmers.gamma.app.client.domain.ClientRepository;
import it.chalmers.gamma.app.client.domain.authority.ClientAuthorityRepository;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.rpc.v1.ClientAuthorityMembers;
import it.chalmers.gamma.rpc.v1.CreateClientAuthorityRequest;
import it.chalmers.gamma.rpc.v1.CreateMyClientRequest;
import it.chalmers.gamma.rpc.v1.CreateOfficialClientRequest;
import it.chalmers.gamma.rpc.v1.DeleteClientAuthorityRequest;
import it.chalmers.gamma.rpc.v1.FieldViolation;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import it.chalmers.gamma.rpc.v1.GetClientRequest;
import it.chalmers.gamma.rpc.v1.ListOfficialClientsRequest;
import it.chalmers.gamma.rpc.v1.ResetClientSecretRequest;
import it.chalmers.gamma.rpc.v1.SetClientAuthorityMembersRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ClientsRpcTest {

  private static final UUID CLIENT = UUID.fromString("6f1c3c3e-6c41-4f43-9d1b-2f0a3a8f2d11");

  private final List<String> calls = new ArrayList<>();

  private final ClientFacade denyingClients =
      new ClientFacade(null, null, null, null, null) {
        @Override
        public Optional<ClientDTO> get(UUID clientUid) {
          calls.add("get");
          throw new AccessGuard.AccessDeniedException();
        }

        @Override
        public String resetClientSecret(UUID clientUid) {
          calls.add("reset");
          return "secret";
        }
      };

  private final ClientFacade allowingClients =
      new ClientFacade(null, null, null, null, null) {
        @Override
        public Optional<ClientDTO> get(UUID clientUid) {
          return clientUid.equals(CLIENT)
              ? Optional.of(client(CLIENT, official()))
              : Optional.empty();
        }

        @Override
        public List<ClientDTO> getAll() {
          return List.of(
              client(CLIENT, official()),
              client(
                  UUID.randomUUID(),
                  new ClientDTO.UserOwner(
                      new PublicProfile(
                          "cid", "nick", "First", "Last", UUID.randomUUID(), 2020, "version"))));
        }

        @Override
        public CreatedClientDTO createUserClient(NewClient newClient) {
          calls.add("create");
          throw new AssertionError("Must not create an invalid client");
        }

        @Override
        public CreatedClientDTO createOfficialClient(NewClient newClient) {
          calls.add("create");
          throw new AssertionError("Must not create an invalid client");
        }
      };

  private final ClientAuthorityFacade authorities =
      new ClientAuthorityFacade(null, null, null, null, null) {
        @Override
        public void create(UUID clientUid, String name, AuthorityMembers members)
            throws ClientAuthorityRepository.ClientAuthorityAlreadyExistsException,
                MemberNotFoundException {
          calls.add("create authority " + name + " with " + members.userIds().size() + " users");
          if (name.equals("taken")) {
            throw new ClientAuthorityRepository.ClientAuthorityAlreadyExistsException(name);
          }
          if (name.equals("nobody")) {
            throw new UserNotFoundException();
          }
        }

        @Override
        public void setMembers(
            UUID clientUid, String name, AuthorityMembers loaded, AuthorityMembers members) {
          calls.add("set members " + name);
          if (name.equals("changed")) {
            throw new StaleDomainObjectException();
          }
        }

        @Override
        public void delete(UUID clientUid, String name) {
          calls.add("delete authority " + name);
        }
      };

  private final SuperGroupFacade superGroups =
      new SuperGroupFacade(null, null, null) {
        @Override
        public List<SuperGroupSummary> getAll() {
          return List.of();
        }
      };

  private ClientsRpc rpc(ClientFacade clients) {
    return new ClientsRpc(clients, this.authorities, null, this.superGroups, null);
  }

  @Test
  void anIdThatIsNotAUuidIsNotFound() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                rpc(this.denyingClients)
                    .getClient(GetClientRequest.newBuilder().setId("1-2-3-4-5").build()));
    assertEquals(RpcCode.NOT_FOUND, error.code());
    assertTrue(this.calls.isEmpty());
  }

  @Test
  void resettingTheSecretOfAClientTheUserMayNotSeeIsDeniedBeforeAnythingChanges() {
    assertThrows(
        AccessGuard.AccessDeniedException.class,
        () ->
            rpc(this.denyingClients)
                .resetClientSecret(
                    ResetClientSecretRequest.newBuilder().setId(CLIENT.toString()).build()));
    assertEquals(List.of("get"), this.calls);
  }

  @Test
  void authoritiesOfAClientTheUserMayNotSeeAreDeniedEvenWithInvalidInput() {
    ClientsRpc rpc = rpc(this.denyingClients);
    assertThrows(
        AccessGuard.AccessDeniedException.class,
        () ->
            rpc.createClientAuthority(
                CreateClientAuthorityRequest.newBuilder()
                    .setClient(CLIENT.toString())
                    .setName("")
                    .build()));
    assertThrows(
        AccessGuard.AccessDeniedException.class,
        () ->
            rpc.setClientAuthorityMembers(
                SetClientAuthorityMembersRequest.newBuilder()
                    .setClient(CLIENT.toString())
                    .setName("existing")
                    .build()));
    assertThrows(
        AccessGuard.AccessDeniedException.class,
        () ->
            rpc.deleteClientAuthority(
                DeleteClientAuthorityRequest.newBuilder()
                    .setClient(CLIENT.toString())
                    .setName("existing")
                    .build()));
    assertEquals(List.of("get", "get", "get"), this.calls);
  }

  @Test
  void anEmptyClientFormGetsAnErrorForEachRequiredField() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                rpc(this.allowingClients)
                    .createMyClient(CreateMyClientRequest.getDefaultInstance()));
    assertEquals(RpcCode.INVALID_ARGUMENT, error.code());
    Map<String, String> violations = violations(error);
    assertEquals("Cannot be empty", violations.get("prettyName"));
    assertEquals("Cannot be empty", violations.get("redirectUrl"));
    assertTrue(this.calls.isEmpty());
  }

  @Test
  void aClientNameOrRedirectUrlThatCannotBeStoredIsAFieldErrorInsteadOfAFailure() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                rpc(this.allowingClients)
                    .createMyClient(
                        CreateMyClientRequest.newBuilder()
                            .setPrettyName("A".repeat(31))
                            .setRedirectUrl("https://example.org/callback#done")
                            .build()));
    Map<String, String> violations = violations(error);
    assertEquals("Must be between 2 and 30", violations.get("prettyName"));
    assertEquals("Cannot contain a fragment (#)", violations.get("redirectUrl"));

    error =
        assertThrows(
            RpcException.class,
            () ->
                rpc(this.allowingClients)
                    .createMyClient(
                        CreateMyClientRequest.newBuilder()
                            .setPrettyName("A".repeat(30))
                            .setRedirectUrl("https://example.org/" + "a".repeat(237))
                            .build()));
    assertEquals(Map.of("redirectUrl", "Must be at most 256 characters"), violations(error));

    error =
        assertThrows(
            RpcException.class,
            () ->
                rpc(this.allowingClients)
                    .createMyClient(
                        CreateMyClientRequest.newBuilder()
                            .setPrettyName("A")
                            .setRedirectUrl("https://example.org/call back")
                            .build()));
    assertEquals(
        Map.of("prettyName", "Must be between 2 and 30", "redirectUrl", "Must be a valid URL"),
        violations(error));
    assertTrue(this.calls.isEmpty());
  }

  @Test
  void anOfficialClientCanOnlyBeRestrictedToSuperGroupsThatExist() {
    List<List<UUID>> asked = new ArrayList<>();
    ClientFacade refusing =
        new ClientFacade(null, null, null, null, null) {
          @Override
          public CreatedClientDTO createOfficialClient(NewClient newClient) {
            asked.add(newClient.restrictions().superGroups());
            throw new ClientRepository.SuperGroupNotFoundRuntimeException();
          }
        };
    UUID gone = UUID.randomUUID();
    CreateOfficialClientRequest.Builder request =
        CreateOfficialClientRequest.newBuilder()
            .setPrettyName("Client")
            .setRedirectUrl("https://example.org/callback")
            .addRestrictions(gone.toString())
            .addRestrictions(gone.toString());

    RpcException error =
        assertThrows(RpcException.class, () -> rpc(refusing).createOfficialClient(request.build()));
    assertEquals(Map.of("restrictions", ClientsRpc.NO_SUCH_SUPER_GROUP), violations(error));
    assertEquals(List.of(List.of(gone)), asked);

    error =
        assertThrows(
            RpcException.class,
            () ->
                rpc(this.allowingClients)
                    .createOfficialClient(request.addRestrictions("not an id").build()));
    assertEquals(Map.of("restrictions", ClientsRpc.NO_SUCH_SUPER_GROUP), violations(error));
    assertTrue(this.calls.isEmpty());
  }

  @Test
  void anAuthorityNameThatIsTakenIsAFieldError() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                rpc(this.allowingClients)
                    .createClientAuthority(
                        CreateClientAuthorityRequest.newBuilder()
                            .setClient(CLIENT.toString())
                            .setName("taken")
                            .build()));
    assertEquals(
        "An authority with the name 'taken' already exists for this client",
        violations(error).get("name"));
    assertEquals(List.of("create authority taken with 0 users"), this.calls);
  }

  @Test
  void anInvalidAuthorityNameIsAFieldError() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                rpc(this.allowingClients)
                    .createClientAuthority(
                        CreateClientAuthorityRequest.newBuilder()
                            .setClient(CLIENT.toString())
                            .setName("A")
                            .build()));
    assertTrue(violations(error).get("name").contains("between 2 and 30"));
    assertTrue(this.calls.isEmpty());
  }

  @Test
  void membersThatAreNotIdsAreRejectedBeforeTheAuthorityIsCreated() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                rpc(this.allowingClients)
                    .createClientAuthority(
                        CreateClientAuthorityRequest.newBuilder()
                            .setClient(CLIENT.toString())
                            .setName("members")
                            .setMembers(ClientAuthorityMembers.newBuilder().addUserIds(""))
                            .build()));
    assertTrue(violations(error).containsKey("members"));
    assertTrue(this.calls.isEmpty());
  }

  @Test
  void aNewAuthorityGetsItsMembersInTheSameCall() {
    rpc(this.allowingClients)
        .createClientAuthority(
            CreateClientAuthorityRequest.newBuilder()
                .setClient(CLIENT.toString())
                .setName("members")
                .setMembers(
                    ClientAuthorityMembers.newBuilder().addUserIds(UUID.randomUUID().toString()))
                .build());
    assertEquals(List.of("create authority members with 1 users"), this.calls);
  }

  @Test
  void aMemberThatDoesNotExistIsAFieldErrorOfTheNewAuthority() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                rpc(this.allowingClients)
                    .createClientAuthority(
                        CreateClientAuthorityRequest.newBuilder()
                            .setClient(CLIENT.toString())
                            .setName("nobody")
                            .setMembers(
                                ClientAuthorityMembers.newBuilder()
                                    .addUserIds(UUID.randomUUID().toString()))
                            .build()));
    assertEquals("A user was not found.", violations(error).get("members"));
  }

  @Test
  void membersThatSomeoneElseChangedMeanwhileAreAborted() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                rpc(this.allowingClients)
                    .setClientAuthorityMembers(
                        SetClientAuthorityMembersRequest.newBuilder()
                            .setClient(CLIENT.toString())
                            .setName("changed")
                            .build()));
    assertEquals(RpcCode.ABORTED, error.code());
    assertEquals(ClientsRpc.AUTHORITY_CHANGED_MEANWHILE, error.getMessage());
  }

  @Test
  void theOfficialClientsAreTheClientsThatNoUserOwns() {
    var clients =
        rpc(this.allowingClients)
            .listOfficialClients(ListOfficialClientsRequest.getDefaultInstance())
            .getClientsList();
    assertEquals(1, clients.size());
    assertEquals(CLIENT.toString(), clients.getFirst().getId());
  }

  private static Map<String, String> violations(RpcException error) {
    return error.details().stream()
        .filter(FieldViolations.class::isInstance)
        .map(FieldViolations.class::cast)
        .flatMap(violations -> violations.getViolationsList().stream())
        .collect(
            Collectors.toMap(FieldViolation::getField, FieldViolation::getMessage, (a, b) -> a));
  }

  private static ClientFacade.ClientDTO.Owner official() {
    return new ClientFacade.ClientDTO.OfficialOwner();
  }

  private static ClientFacade.ClientDTO client(UUID uid, ClientFacade.ClientDTO.Owner owner) {
    return new ClientFacade.ClientDTO(
        uid,
        "client-id",
        "https://example.org/callback",
        "Client",
        "",
        "",
        Optional.empty(),
        null,
        owner);
  }
}
