package it.chalmers.gamma.clients;

import static it.chalmers.gamma.clients.Requests.clients;
import static it.chalmers.gamma.clients.Requests.page;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ClientAuthority;
import it.chalmers.gamma.rpc.v1.ClientDetails;
import it.chalmers.gamma.rpc.v1.ClientOwner;
import it.chalmers.gamma.rpc.v1.ClientPost;
import it.chalmers.gamma.rpc.v1.ClientSuperGroup;
import it.chalmers.gamma.rpc.v1.ClientSuperGroupPost;
import it.chalmers.gamma.rpc.v1.ClientUser;
import it.chalmers.gamma.rpc.v1.GetClientFormOptionsRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ClientPageTest extends GammaTest {

  private Person alice;
  private Given.Client client;
  private Browser owner;

  @BeforeEach
  void aliceOwnsAClient() {
    this.alice = given.member("alice");
    this.client = given.clientOf(this.alice, "own");
    this.owner = signIn(this.alice);
  }

  @Test
  void theOwnerIsNotShownTheirOwnContact() {
    var page = page(this.owner, this.client.id());

    assertThat(page.getOwnedByMe()).isTrue();
    assertThat(page.hasOwner()).isFalse();
  }

  @Test
  void adminsAreShownHowToReachTheOwner() {
    db.update("UPDATE g_user SET nick='Ally' WHERE cid='alice'");

    var page = page(signIn(given.admin("admin")), this.client.id());

    assertThat(page.getOwnedByMe()).isFalse();
    assertThat(page.getOwner())
        .isEqualTo(
            ClientOwner.newBuilder()
                .setUserId(this.alice.id())
                .setNick("Ally")
                .setEmail("alice@example.org")
                .setMailto("mailto:alice@example.org")
                .build());
  }

  @Test
  void anOfficialClientHasNoOwner() {
    var page = page(signIn(given.admin("admin")), given.officialClient("official").id());

    assertThat(page.getOwnedByMe()).isFalse();
    assertThat(page.hasOwner()).isFalse();
  }

  @Test
  void onlyTheApiKeyOfTheClientItselfIsShown() {
    given.keyOf(given.clientOf(this.alice, "other"));
    assertThat(page(this.owner, this.client.id()).hasApiKey()).isFalse();

    var key = given.keyOf(this.client);

    assertThat(page(this.owner, this.client.id()).getApiKey().getId()).isEqualTo(key.id());
  }

  @Test
  void whoApprovedTheClientIsSortedByNick() {
    for (String cid : List.of("bruno", "carol", "david")) {
      given.approval(given.member(cid), this.client);
    }
    given.approval(given.member("ernst"), given.officialClient("other"));
    db.update("UPDATE g_user SET nick='anna' WHERE cid='carol'");
    db.update("UPDATE g_user SET nick='Beta' WHERE cid='david'");

    assertThat(page(this.owner, this.client.id()).getApprovalsList())
        .extracting(ClientUser::getFullName)
        .containsExactly("Test 'anna' Person", "Test 'Beta' Person", "Test 'bruno' Person");
  }

  @Test
  void aLockedAccountThatApprovedIsShownOnlyToAdmins() {
    var bruno = given.lockedMember("bruno");
    given.approval(bruno, this.client);

    assertThat(page(this.owner, this.client.id()).getApprovalsList()).isEmpty();
    assertThat(page(signIn(given.admin("admin")), this.client.id()).getApprovalsList())
        .containsExactly(user(bruno, "bruno"));
  }

  @Test
  void aLockedAccountWithAnAuthorityIsShownOnlyToAdmins() {
    var bruno = given.lockedMember("bruno");
    given.authority(this.client, "staff", this.alice, bruno);

    assertThat(page(this.owner, this.client.id()).getAuthorities(0).getUsersList())
        .containsExactly(user(this.alice, "alice"));
    assertThat(
            page(signIn(given.admin("admin")), this.client.id()).getAuthorities(0).getUsersList())
        .containsExactly(user(this.alice, "alice"), user(bruno, "bruno"));
  }

  @Test
  void theMembersOfAnAuthorityAreShownInOrder() {
    var chairman = given.post("Chairman");
    var treasurer = given.post("Treasurer");
    var secretary = given.post("Secretary");
    var member = given.post("Member");
    var digit = superGroup("digit", "digIT");
    var board = superGroup("board", "Board");
    var armit = superGroup("armit", "armIT");
    var bruno = given.member("bruno");
    db.update("UPDATE g_user SET nick='Zed' WHERE cid='alice'");
    given.authority(this.client, "staff", this.alice, bruno);
    given.authorityOfSuperGroup(this.client, "staff", digit);
    given.authorityOfSuperGroup(this.client, "staff", board);
    given.authorityOfSuperGroup(this.client, "staff", armit);
    given.authorityOfPost(this.client, "staff", digit, member);
    given.authorityOfPost(this.client, "staff", digit, secretary);
    given.authorityOfPost(this.client, "staff", digit, treasurer);
    given.authorityOfPost(this.client, "staff", digit, chairman);
    given.authorityOfPost(this.client, "staff", armit, member);

    assertThat(page(this.owner, this.client.id()).getAuthoritiesList())
        .containsExactly(
            ClientAuthority.newBuilder()
                .setName("staff")
                .addSuperGroups(group(armit, "armIT"))
                .addSuperGroups(group(board, "Board"))
                .addSuperGroups(group(digit, "digIT"))
                .addSuperGroupPosts(post(armit, "armIT", member, "Member"))
                .addSuperGroupPosts(post(digit, "digIT", chairman, "Chairman"))
                .addSuperGroupPosts(post(digit, "digIT", treasurer, "Treasurer"))
                .addSuperGroupPosts(post(digit, "digIT", secretary, "Secretary"))
                .addSuperGroupPosts(post(digit, "digIT", member, "Member"))
                .addUsers(user(bruno, "bruno"))
                .addUsers(user(this.alice, "Zed"))
                .build());
  }

  @Test
  void theAuthoritiesOfAnotherClientAreNotShown() {
    var other = given.clientOf(this.alice, "other");
    var digit = given.superGroup("digit", "committee");
    given.authority(other, "staff", this.alice);
    given.authorityOfSuperGroup(other, "staff", digit);
    given.authorityOfPost(other, "staff", digit, given.post("Chairman"));
    given.authority(this.client, "staff");

    assertThat(page(this.owner, this.client.id()).getAuthoritiesList())
        .containsExactly(ClientAuthority.newBuilder().setName("staff").build());
  }

  @Test
  void manyAuthoritiesTakeNoMoreQueriesThanOne() {
    fillAuthority("first");
    page(this.owner, this.client.id());

    withinQueries(14, () -> page(this.owner, this.client.id()));
    for (char c = 'a'; c <= 'j'; c++) fillAuthority("staff" + c);
    ClientDetails page = withinQueries(14, () -> page(this.owner, this.client.id()));

    assertThat(page.getAuthoritiesList()).hasSize(11);
  }

  private void fillAuthority(String name) {
    var superGroup = given.superGroup(name, "committee");
    given.authority(this.client, name, given.member(name), given.member(name + "too"));
    given.authorityOfSuperGroup(this.client, name, superGroup);
    given.authorityOfPost(this.client, name, superGroup, given.post(name));
  }

  @Test
  void theFormOffersEverySuperGroupAndPostByName() {
    superGroup("digit", "digIT");
    superGroup("armit", "armIT");
    superGroup("board", "Board");
    given.post("Treasurer");
    given.post("chairman");

    var options =
        clients(this.owner).getClientFormOptions(GetClientFormOptionsRequest.getDefaultInstance());

    assertThat(options.getSuperGroupsList())
        .extracting(ClientSuperGroup::getPrettyName)
        .containsExactly("armIT", "Board", "digIT");
    assertThat(options.getPostsList())
        .extracting(ClientPost::getEnName)
        .containsExactly("chairman", "Treasurer");
  }

  private UUID superGroup(String name, String prettyName) {
    var id = given.superGroup(name, "committee");
    db.update("UPDATE g_super_group SET pretty_name=? WHERE super_group_id=?", prettyName, id);
    return id;
  }

  private static ClientUser user(Person person, String nick) {
    return ClientUser.newBuilder()
        .setId(person.id())
        .setNick(nick)
        .setFullName("Test '" + nick + "' Person")
        .build();
  }

  private static ClientSuperGroup group(UUID id, String name) {
    return ClientSuperGroup.newBuilder().setId(id.toString()).setPrettyName(name).build();
  }

  private static ClientSuperGroupPost post(
      UUID superGroup, String superGroupName, UUID post, String name) {
    return ClientSuperGroupPost.newBuilder()
        .setSuperGroup(group(superGroup, superGroupName))
        .setPost(ClientPost.newBuilder().setId(post.toString()).setEnName(name))
        .build();
  }
}
