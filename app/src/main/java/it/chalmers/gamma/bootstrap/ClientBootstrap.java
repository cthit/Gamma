package it.chalmers.gamma.bootstrap;

import static java.util.stream.Collectors.toSet;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.clients.ApiKeyFacade;
import it.chalmers.gamma.clients.Authorities;
import it.chalmers.gamma.clients.AuthorityMembers;
import it.chalmers.gamma.clients.Client;
import it.chalmers.gamma.clients.Clients;
import it.chalmers.gamma.clients.Scope;
import it.chalmers.gamma.groups.PostId;
import it.chalmers.gamma.groups.SuperGroupId;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Text;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class ClientBootstrap {

  private static final Logger LOGGER = LoggerFactory.getLogger(ClientBootstrap.class);

  private final MockData mockData;
  private final Clients clients;
  private final Authorities authorities;
  private final ApiKeyFacade apiKeys;
  private final PasswordEncoder passwordEncoder;
  private final BootstrapSettings bootstrapSettings;

  public ClientBootstrap(
      MockData mockData,
      Clients clients,
      Authorities authorities,
      ApiKeyFacade apiKeys,
      PasswordEncoder passwordEncoder,
      BootstrapSettings bootstrapSettings) {
    this.mockData = mockData;
    this.clients = clients;
    this.authorities = authorities;
    this.apiKeys = apiKeys;
    this.passwordEncoder = passwordEncoder;
    this.bootstrapSettings = bootstrapSettings;
  }

  public void createClients() {
    if (!this.bootstrapSettings.mocking()
        || this.mockData.clients().isEmpty()
        || this.clients.hasAny()) {
      return;
    }

    LOGGER.info("========== CLIENT BOOTSTRAP ==========");

    for (MockData.MockClient mockClient : this.mockData.clients()) {
      if (mockClient.apiKey() != null) {
        this.apiKeys.createForClient(
            new ApiKeyId(mockClient.apiKey().id()),
            mockClient.apiKey().token(),
            mockClient.prettyName());
      }
      Client client = toClient(mockClient);
      this.clients.add(client);

      for (MockData.MockClientAuthority mockAuthority : mockClient.authorities()) {
        try {
          createAuthority(client, mockAuthority);
        } catch (Refusal e) {
          LOGGER.error("Error creating client authority: " + mockAuthority.name() + ";");
        }
      }

      LOGGER.info(
          "Client "
              + mockClient.prettyName()
              + " has been created with client id: "
              + mockClient.clientId()
              + ", client secret: "
              + mockClient.clientSecret()
              + " and redirect url: "
              + mockClient.redirectUrl());

      if (mockClient.apiKey() != null) {
        LOGGER.info(
            "Client "
                + mockClient.prettyName()
                + " has the client api key with id: "
                + mockClient.apiKey().id()
                + " and token: "
                + mockClient.apiKey().token());
      }
    }

    LOGGER.info("==========                  ==========");
  }

  private Client toClient(MockData.MockClient mockClient) {
    ApiKeyId apiKey = mockClient.apiKey() == null ? null : new ApiKeyId(mockClient.apiKey().id());
    return new Client(
        new ClientUid(mockClient.id()),
        mockClient.clientId(),
        this.passwordEncoder.encode(mockClient.clientSecret()),
        mockClient.redirectUrl(),
        mockClient.prettyName(),
        new Text(mockClient.description().sv(), mockClient.description().en()),
        mockClient.ownerId() == null ? null : new UserId(mockClient.ownerId()),
        mockClient.emailScope() ? Set.of(Scope.PROFILE, Scope.EMAIL) : Set.of(Scope.PROFILE),
        List.of(),
        apiKey);
  }

  private void createAuthority(Client client, MockData.MockClientAuthority mockAuthority) {
    this.authorities.create(
        client.uid(),
        mockAuthority.name(),
        new AuthorityMembers(
            orEmpty(mockAuthority.superGroupIds()).stream().map(SuperGroupId::new).collect(toSet()),
            orEmpty(mockAuthority.superGroupPosts()).stream()
                .map(superGroupPost ->
                    new AuthorityMembers.PostIn(
                        new SuperGroupId(superGroupPost.superGroupId()),
                        new PostId(superGroupPost.postId())))
                .collect(toSet()),
            orEmpty(mockAuthority.userIds()).stream().map(UserId::new).collect(toSet())));
  }

  private static <T> List<T> orEmpty(List<T> list) {
    return list == null ? List.of() : list;
  }
}
