package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.STALE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import it.chalmers.gamma.rpc.v1.CreatePostRequest;
import it.chalmers.gamma.rpc.v1.DeletePostRequest;
import it.chalmers.gamma.rpc.v1.DeletePostResponse;
import it.chalmers.gamma.rpc.v1.GetPostRequest;
import it.chalmers.gamma.rpc.v1.GetPostResponse;
import it.chalmers.gamma.rpc.v1.ListPostsRequest;
import it.chalmers.gamma.rpc.v1.PostServiceRpc;
import it.chalmers.gamma.rpc.v1.UpdatePostRequest;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class PostsTest extends GammaTest {

  private static final String STILL_HELD =
      "Members of groups still have this post. Remove them from it first.";

  private Person alice;
  private UUID chairman;
  private PostServiceRpc posts;

  @BeforeEach
  void onePost() {
    this.alice = this.given.admin("alice");
    this.chairman = this.given.post("Chairman");
    this.db.update("UPDATE g_post SET email_prefix='ordf'");
    this.posts = signIn(this.alice).rpc(PostServiceRpc.class);
  }

  @Test
  void aNewPostHasWhatTheFormSaidAndComesLast() {
    var created =
        posts.createPost(
            CreatePostRequest.newBuilder()
                .setSvName("Kassör")
                .setEnName("Cashier")
                .setEmailPrefix("kassor.digit")
                .build());

    assertThat(shown(created.getId()))
        .isEqualTo(
            GetPostResponse.newBuilder()
                .setId(created.getId())
                .setSvName("Kassör")
                .setEnName("Cashier")
                .setEmailPrefix("kassor.digit")
                .setVersion(1)
                .build());
    var last = posts.listPosts(ListPostsRequest.getDefaultInstance()).getPosts(1);
    assertThat(last.getId()).isEqualTo(created.getId());
    assertThat(last.getSvName()).isEqualTo("Kassör");
    assertThat(last.getEnName()).isEqualTo("Cashier");
    assertThat(last.getOrder()).isEqualTo(1);
  }

  @Test
  @Tag("known-issue")
  void aPostNameCanCurrentlyConsistOfOnlySpaces() {
    var created =
        posts.createPost(CreatePostRequest.newBuilder().setSvName(" ").setEnName(" Boss ").build());

    assertThat(shown(created.getId()).getSvName()).isEqualTo(" ");
    assertThat(shown(created.getId()).getEnName()).isEqualTo(" Boss ");
  }

  @Test
  void everyInvalidFieldOfANewPostIsReportedAtOnce() {
    var refused =
        refused(() ->
            posts.createPost(
                CreatePostRequest.newBuilder()
                    .setEnName("<b>")
                    .setEmailPrefix("x".repeat(21))
                    .build()));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .containsExactly(
            entry("svName", "Cannot be empty"),
            entry("enName", "Cannot have illegal html characters"),
            entry("emailPrefix", "Must be at most 20 characters"));
    assertThat(count("g_post")).isOne();
  }

  @Test
  void anEmailPrefixRejectsSpacesAndEmptyParts() {
    for (String prefix : List.of("ordf@digit", ".ordf", "ordf.", "ordf..digit", " ordf")) {
      var refused = refused(() -> posts.updatePost(edit(1).setEmailPrefix(prefix).build()));

      assertThat(refused.fields())
          .containsExactly(
              entry(
                  "emailPrefix",
                  "Email prefix most be letters of a - z, and each word must be seperated by a dot"));
    }
    assertUnchanged();
  }

  @Test
  @Tag("known-issue")
  void theEmailPrefixRuleAndItsMessageDisagree() {
    var refused = refused(() -> posts.updatePost(edit(1).setEmailPrefix("a.b.c").build()));
    assertThat(refused.fields()).containsKey("emailPrefix");

    posts.updatePost(edit(1).setEmailPrefix("Chair2").build());
    assertThat(shown(chairman.toString()).getEmailPrefix()).isEqualTo("Chair2");
  }

  @Test
  void anEmailPrefixMayHaveTwentyCharactersAndANameTwoThousandAndFortyEight() {
    String prefix = "x".repeat(20);
    String name = "x".repeat(2048);

    posts.updatePost(edit(1).setEmailPrefix(prefix).setEnName(name).build());
    var longer = refused(() -> posts.updatePost(edit(2).setEnName(name + "x").build()));

    assertThat(shown(chairman.toString()).getEmailPrefix()).isEqualTo(prefix);
    assertThat(shown(chairman.toString()).getEnName()).isEqualTo(name);
    assertThat(longer.fields()).containsOnlyKeys("enName");
  }

  @Test
  void onlyAdminsSeeTheEmailPrefix() {
    var member = signIn(given.member("bruno")).rpc(PostServiceRpc.class);
    var request = GetPostRequest.newBuilder().setId(chairman.toString()).build();

    assertThat(member.getPost(request).getEmailPrefix()).isEmpty();
    assertThat(member.getPost(request).getEnName()).isEqualTo("Chairman");
    assertThat(posts.getPost(request).getEmailPrefix()).isEqualTo("ordf");
  }

  @Test
  void anEditChangesThePostAndRaisesItsVersionByOne() {
    posts.updatePost(edit(1).setEmailPrefix("").build());

    var shown = shown(chairman.toString());
    assertThat(shown.getSvName()).isEqualTo("Boss (sv)");
    assertThat(shown.getEnName()).isEqualTo("Boss");
    assertThat(shown.getEmailPrefix()).isEmpty();
    assertThat(shown.getVersion()).isEqualTo(2);
    assertThat(count("g_text")).isOne();
  }

  @Test
  void anEditOfAnOlderVersionIsRefused() {
    db.update("UPDATE g_post SET version=2");

    var refused = refused(() -> posts.updatePost(edit(1).build()));

    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(refused.text()).isEqualTo(STALE);
    assertThat(shown(chairman.toString()).getEnName()).isEqualTo("Chairman");
  }

  @Test
  void onlyOneOfTwoSavesAtTheSameTimeIsAccepted() {
    var other = signIn(alice).rpc(PostServiceRpc.class);

    var calls =
        hold("SELECT 1 FROM g_post WHERE post_id=? FOR UPDATE", chairman)
            .inOrder(
                () -> posts.updatePost(edit(1).setEnName("King").build()),
                () -> other.updatePost(edit(1).setEnName("Queen").build()));

    assertThat(calls).extracting(Background::outcome).containsExactlyInAnyOrder("done", "aborted");
    assertThat(shown(chairman.toString()).getVersion()).isEqualTo(2);
  }

  @Test
  void anOldPostWithoutAVersionIsSavedOnceFromTheSameForm() {
    db.update("UPDATE g_post SET version=NULL");
    assertThat(shown(chairman.toString()).getVersion()).isZero();

    posts.updatePost(edit(0).build());
    var second = refused(() -> posts.updatePost(edit(0).setEnName("King").build()));

    assertThat(second.code()).isEqualTo("aborted");
    assertThat(shown(chairman.toString()).getEnName()).isEqualTo("Boss");
    assertThat(shown(chairman.toString()).getVersion()).isEqualTo(1);
  }

  @Test
  void aPostDeletedDuringTheSaveDoesNotComeBack() {
    var refused =
        refused(() ->
            hold("SELECT 1 FROM g_post WHERE post_id=? FOR UPDATE", chairman)
                .during(
                    () -> posts.updatePost(edit(1).build()),
                    other -> other.update("DELETE FROM g_post WHERE post_id=?", chairman)));

    assertNotFound(refused);
    assertThat(count("g_post")).isZero();
  }

  @Test
  void aPostThatDoesNotExistIsNotFound() {
    for (String id : new String[] {"chairman", UUID.randomUUID().toString()}) {
      assertNotFound(refused(() -> shown(id)));
      assertNotFound(refused(() -> posts.updatePost(edit(1).setId(id).build())));
      assertNotFound(refused(() -> delete(id)));
    }
    assertThat(count("g_post")).isOne();
  }

  @Test
  void aDeletedPostLeavesNoTextBehind() {
    delete(chairman.toString());

    assertNotFound(refused(() -> shown(chairman.toString())));
    assertThat(posts.listPosts(ListPostsRequest.getDefaultInstance()).getPostsList()).isEmpty();
    assertThat(count("g_text")).isZero();
  }

  @Test
  void aPostThatSomeoneHoldsIsNotDeleted() {
    var digit25 = given.group("digit-25", given.committee("digit"));
    given.membership(given.lockedMember("locke"), digit25, chairman);

    var refused = refused(() -> delete(chairman.toString()));

    assertStillHeld(refused);
  }

  @Test
  void aPostGivenToSomeoneWhileItIsDeletedIsKept() {
    var digit25 = given.group("digit-25", given.committee("digit"));

    var refused =
        refused(() ->
            hold(other -> new Given(other).membership(alice, digit25, chairman))
                .during(() -> delete(chairman.toString())));

    assertStillHeld(refused);
  }

  @Test
  void aDeletedPostDisappearsFromTheAuthoritiesOfClients() {
    var digit = given.committee("digit");
    var client = given.officialClient("calendar").uuid();
    db.update(
        "INSERT INTO g_client_authority(client_uid,authority_name,created_at) VALUES(?,'editor',now())",
        client);
    db.update(
        """
        INSERT INTO g_client_authority_super_group_post(client_uid,authority_name,super_group_id,post_id,created_at)
        VALUES(?,'editor',?,?,now())
        """,
        client,
        digit,
        chairman);

    delete(chairman.toString());

    assertThat(count("g_client_authority_super_group_post")).isZero();
    assertThat(count("g_client_authority")).isOne();
  }

  private UpdatePostRequest.Builder edit(int version) {
    return UpdatePostRequest.newBuilder()
        .setId(chairman.toString())
        .setVersion(version)
        .setSvName("Boss (sv)")
        .setEnName("Boss")
        .setEmailPrefix("boss");
  }

  private DeletePostResponse delete(String id) {
    return posts.deletePost(DeletePostRequest.newBuilder().setId(id).build());
  }

  private GetPostResponse shown(String id) {
    return posts.getPost(GetPostRequest.newBuilder().setId(id).build());
  }

  private void assertUnchanged() {
    var shown = shown(chairman.toString());
    assertThat(shown.getEnName()).isEqualTo("Chairman");
    assertThat(shown.getEmailPrefix()).isEqualTo("ordf");
    assertThat(shown.getVersion()).isEqualTo(1);
  }

  private void assertStillHeld(Refused refused) {
    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo(STILL_HELD);
    assertUnchanged();
    assertThat(db.queryForList("SELECT post_id FROM g_membership", UUID.class))
        .containsExactly(chairman);
  }

  private static void assertNotFound(Refused refused) {
    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("The post was not found.");
  }
}
