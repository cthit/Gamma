package it.chalmers.gamma.clients;

import static it.chalmers.gamma.clients.Requests.changeAuthority;
import static it.chalmers.gamma.clients.Requests.clients;
import static it.chalmers.gamma.clients.Requests.delete;
import static it.chalmers.gamma.clients.Requests.deleteAuthority;
import static it.chalmers.gamma.clients.Requests.nobody;
import static it.chalmers.gamma.clients.Requests.post;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.DeletePostRequest;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.DeleteUserRequest;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.PostServiceRpc;
import it.chalmers.gamma.rpc.v1.SuperGroupsServiceRpc;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ClientCascadesTest extends GammaTest {
  private Person admin;
  private UUID digit;
  private UUID chair;

  @BeforeEach
  void aPostAndASuperGroup() {
    this.admin = given.admin("admin");
    this.digit = given.committee("digit");
    this.chair = given.post("Chair");
  }

  @Test
  void aPostAndAClientUsingItTwiceCanBeDeletedTogether() {
    var client = given.officialClient("Wiki");
    var service = clients(signIn(this.admin));

    deleteClientAndPost(client, () -> service.deleteClient(delete(client.id())));
  }

  @Test
  void deletingTheOwnerAndThePostRemovesBothAuthoritiesOfTheirClient() {
    var owner = given.member("alice");
    var client = given.clientOf(owner, "Calendar");
    var people = signIn(this.admin).rpc(PeopleServiceRpc.class);
    var remove = DeleteUserRequest.newBuilder().setId(owner.id()).build();

    deleteClientAndPost(client, () -> people.deleteUser(remove));

    assertThat(count("g_user WHERE user_id=?", owner.uuid())).isZero();
  }

  private void deleteClientAndPost(Given.Client client, Runnable removeClient) {
    given.authority(client, "first");
    given.authority(client, "second");
    given.authorityOfPost(client, "second", this.digit, this.chair);
    given.authorityOfPost(client, "first", this.digit, this.chair);
    var posts = signIn(this.admin).rpc(PostServiceRpc.class);
    var remove = DeletePostRequest.newBuilder().setId(this.chair.toString()).build();

    var removals =
        hold("SELECT 1 FROM g_client_authority_super_group_post WHERE authority_name='first' FOR UPDATE")
            .inOrder(removeClient, () -> posts.deletePost(remove));

    assertThat(removals).extracting(Background::outcome).containsExactly("done", "done");
    assertThat(count("g_post")).isZero();
    assertThat(count("g_client")).isZero();
    assertThat(count("g_client_authority")).isZero();
    assertThat(count("g_client_authority_super_group_post")).isZero();
  }

  @Test
  void aSuperGroupAndAnAuthorityUsingTwoOfItsPostsCanBeDeletedTogether() {
    var client = given.officialClient("Wiki");
    given.authorityOfPost(client, "staff", this.digit, given.post("Treasurer"));
    given.authorityOfPost(client, "staff", this.digit, this.chair);
    var service = clients(signIn(this.admin));

    var removals =
        hold("SELECT 1 FROM g_super_group WHERE super_group_id=? FOR UPDATE", this.digit)
            .inOrder(
                this::deleteSuperGroup,
                () -> service.deleteClientAuthority(deleteAuthority(client.id(), "staff")));

    assertThat(removals).extracting(Background::outcome).containsExactly("done", "done");
    assertThat(count("g_super_group")).isZero();
    assertThat(count("g_client_authority")).isZero();
    assertThat(count("g_client_authority_super_group_post")).isZero();
  }

  @Test
  void deletingASuperGroupMakesTheLoadedPostsOfAnAuthorityStale() {
    var client = given.officialClient("Wiki");
    var treasurer = given.post("Treasurer");
    given.authorityOfPost(client, "staff", this.digit, treasurer);
    given.authorityOfPost(client, "staff", this.digit, this.chair);
    var service = clients(signIn(this.admin));
    var loaded = post(this.digit, this.chair).mergeFrom(post(this.digit, treasurer).build());
    var edit = changeAuthority(client.id(), "staff", loaded, nobody());

    var calls =
        hold(
                "SELECT 1 FROM g_client_authority_super_group_post WHERE post_id=? FOR UPDATE",
                this.chair)
            .inOrder(this::deleteSuperGroup, () -> service.setClientAuthorityMembers(edit));

    assertThat(calls).extracting(Background::outcome).containsExactly("done", "aborted");
    assertThat(count("g_super_group")).isZero();
    assertThat(count("g_client_authority")).isOne();
    assertThat(count("g_client_authority_super_group_post")).isZero();
  }

  private void deleteSuperGroup() {
    signIn(this.admin)
        .rpc(SuperGroupsServiceRpc.class)
        .deleteSuperGroup(
            DeleteSuperGroupRequest.newBuilder().setId(this.digit.toString()).build());
  }
}
