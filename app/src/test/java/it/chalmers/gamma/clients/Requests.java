package it.chalmers.gamma.clients;

import it.chalmers.gamma.rpc.v1.ClientAuthorityMembers;
import it.chalmers.gamma.rpc.v1.ClientDetails;
import it.chalmers.gamma.rpc.v1.ClientSuperGroupPostIds;
import it.chalmers.gamma.rpc.v1.ClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.CreateClientAuthorityRequest;
import it.chalmers.gamma.rpc.v1.CreateMyClientRequest;
import it.chalmers.gamma.rpc.v1.CreateOfficialClientRequest;
import it.chalmers.gamma.rpc.v1.DeleteClientAuthorityRequest;
import it.chalmers.gamma.rpc.v1.DeleteClientRequest;
import it.chalmers.gamma.rpc.v1.GetClientRequest;
import it.chalmers.gamma.rpc.v1.ResetClientSecretRequest;
import it.chalmers.gamma.rpc.v1.SetClientAuthorityMembersRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Person;
import java.util.Arrays;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/** The requests that the tests of clients repeat. */
final class Requests {

  static final String NOT_AUTHORIZED = "You are not authorized to view this page.";
  static final String CLIENT_NOT_FOUND = "This client was not found.";
  static final String MODIFIED_MEANWHILE =
      "This item was modified by someone else while you were editing it. Reload the page to get"
          + " the latest version, then apply your changes again.";

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private Requests() {}

  static ClientsServiceRpc clients(Browser browser) {
    return browser.rpc(ClientsServiceRpc.class);
  }

  static ClientDetails page(Browser browser, String client) {
    return clients(browser)
        .getClient(GetClientRequest.newBuilder().setId(client).build())
        .getClient();
  }

  static CreateOfficialClientRequest.Builder officialClient(String name) {
    return CreateOfficialClientRequest.newBuilder()
        .setPrettyName(name)
        .setRedirectUrl("https://example.org/callback");
  }

  static CreateMyClientRequest.Builder myClient(String name) {
    return CreateMyClientRequest.newBuilder()
        .setPrettyName(name)
        .setRedirectUrl("https://example.org/callback");
  }

  static ResetClientSecretRequest resetSecret(String client) {
    return ResetClientSecretRequest.newBuilder().setId(client).build();
  }

  static DeleteClientRequest delete(String client) {
    return DeleteClientRequest.newBuilder().setId(client).build();
  }

  static ClientAuthorityMembers.Builder nobody() {
    return ClientAuthorityMembers.newBuilder();
  }

  static ClientAuthorityMembers.Builder people(Person... people) {
    return nobody().addAllUserIds(Arrays.stream(people).map(Person::id).toList());
  }

  static ClientAuthorityMembers.Builder superGroup(UUID superGroup) {
    return nobody().addSuperGroupIds(superGroup.toString());
  }

  static ClientAuthorityMembers.Builder post(UUID superGroup, UUID post) {
    return nobody()
        .addSuperGroupPosts(
            ClientSuperGroupPostIds.newBuilder()
                .setSuperGroupId(superGroup.toString())
                .setPostId(post.toString()));
  }

  static CreateClientAuthorityRequest newAuthority(
      String client, String name, ClientAuthorityMembers.Builder members) {
    return CreateClientAuthorityRequest.newBuilder()
        .setClient(client)
        .setName(name)
        .setMembers(members)
        .build();
  }

  static SetClientAuthorityMembersRequest changeAuthority(
      String client,
      String name,
      ClientAuthorityMembers.Builder loaded,
      ClientAuthorityMembers.Builder members) {
    return SetClientAuthorityMembersRequest.newBuilder()
        .setClient(client)
        .setName(name)
        .setLoadedMembers(loaded)
        .setMembers(members)
        .build();
  }

  static DeleteClientAuthorityRequest deleteAuthority(String client, String name) {
    return DeleteClientAuthorityRequest.newBuilder().setClient(client).setName(name).build();
  }

  /** Without white space, but with everything in the order it is written here. */
  static String json(String readable) {
    return JSON.writeValueAsString(JSON.readTree(readable));
  }
}
