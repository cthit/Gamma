package it.chalmers.gamma.groups;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;

import it.chalmers.gamma.rpc.v1.CreatePostRequest;
import it.chalmers.gamma.rpc.v1.DeletePostRequest;
import it.chalmers.gamma.rpc.v1.GetPostRequest;
import it.chalmers.gamma.rpc.v1.GetPostResponse;
import it.chalmers.gamma.rpc.v1.ListPostsRequest;
import it.chalmers.gamma.rpc.v1.ListedPost;
import it.chalmers.gamma.rpc.v1.PostHolder;
import it.chalmers.gamma.rpc.v1.PostHolderGroup;
import it.chalmers.gamma.rpc.v1.PostServiceRpc;
import it.chalmers.gamma.rpc.v1.UpdatePostRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Picture;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PostPageTest extends GammaTest {

  @Test
  void holdersAreGroupedBySuperGroupNewestFirst() {
    var chairman = given.post("Chairman");
    var treasurer = given.post("Treasurer");
    var digit = given.superGroup("digIT", "committee");
    var digit22 = given.group("digit22", digit, 2022, null);
    var digit24 = given.group("digit24", digit, 2024, 2025);
    given.images(digit24, "us.png", null);
    var alice = given.member("alice");
    var bella = given.member("bella");
    given.avatar(bella, "bella.png");
    given.membership(alice, digit22, chairman);
    given.membership(bella, digit24, chairman);
    given.membership(alice, digit24, treasurer);
    var didit = given.superGroup("didIT", "alumni");
    var undated = given.group("didit", didit);
    db.update("UPDATE g_group SET created_at='2023-02-01 12:00' WHERE group_id=?", undated);
    given.membership(alice, undated, chairman);

    var page = page(signIn(alice), chairman);

    assertThat(page)
        .isEqualTo(
            GetPostResponse.newBuilder()
                .setId(chairman.toString())
                .setSvName("Chairman (sv)")
                .setEnName("Chairman")
                .setVersion(1)
                .addHolders(
                    PostHolderGroup.newBuilder()
                        .setSuperGroupId(digit.toString())
                        .setSuperGroupName("digIT")
                        .setLatestGroupId(digit24.toString())
                        .setLatestGroupAvatarVersion(Picture.versionOf("us.png"))
                        .addHolders(
                            PostHolder.newBuilder()
                                .setUserId(bella.id())
                                .setNick("bella")
                                .setGroupId(digit24.toString())
                                .setGroupLabel("24/25")
                                .setAvatarVersion(Picture.versionOf("bella.png")))
                        .addHolders(
                            PostHolder.newBuilder()
                                .setUserId(alice.id())
                                .setNick("alice")
                                .setGroupId(digit22.toString())
                                .setGroupLabel("22")
                                .setAvatarVersion(Picture.NO_AVATAR)))
                .addHolders(
                    PostHolderGroup.newBuilder()
                        .setSuperGroupId(didit.toString())
                        .setSuperGroupName("didIT")
                        .setAlumni(true)
                        .setLatestGroupId(undated.toString())
                        .setLatestGroupAvatarVersion(Picture.NO_GROUP_AVATAR)
                        .addHolders(
                            PostHolder.newBuilder()
                                .setUserId(alice.id())
                                .setNick("alice")
                                .setGroupId(undated.toString())
                                .setGroupLabel("didit")
                                .setAvatarVersion(Picture.NO_AVATAR)))
                .build());
  }

  @Test
  void theNewestGroupIsLinkedEvenWhenNobodyThereHoldsThePost() {
    var chairman = given.post("Chairman");
    var digit = given.superGroup("digIT", "committee");
    var alice = given.member("alice");
    var digit22 = given.group("digit22", digit, 2022, null);
    given.membership(alice, digit22, chairman);
    var digit24 = given.group("digit24", digit, 2024, null);
    given.images(digit24, "us.png", null);
    given.group("other", given.superGroup("other", "committee"));

    var holders = page(signIn(alice), chairman).getHoldersList();

    assertThat(holders)
        .extracting(PostHolderGroup::getLatestGroupId, PostHolderGroup::getLatestGroupAvatarVersion)
        .containsExactly(tuple(digit24.toString(), Picture.versionOf("us.png")));
    assertThat(holders.getFirst().getHoldersList())
        .extracting(PostHolder::getGroupId)
        .containsExactly(digit22.toString());
  }

  @Test
  void twoPeopleCanHoldThePostInTheSameGroup() {
    var chairman = given.post("Chairman");
    var group = given.group("digit24", given.superGroup("digIT", "committee"));
    var alice = given.member("alice");
    given.membership(alice, group, chairman);
    given.membership(given.member("bella"), group, chairman);

    var holders = page(signIn(alice), chairman).getHoldersList();

    assertThat(holders).hasSize(1);
    assertThat(holders.getFirst().getHoldersList())
        .extracting(PostHolder::getNick)
        .containsExactlyInAnyOrder("alice", "bella");
  }

  @Test
  void onlyAdminsSeeTheEmailPrefix() {
    var chairman = given.post("Chairman", "ordf");

    assertThat(page(signIn(given.member("alice")), chairman).getEmailPrefix()).isEmpty();
    assertThat(page(signIn(given.admin("bella")), chairman).getEmailPrefix()).isEqualTo("ordf");
  }

  @Test
  void postsAreListedInTheirOrder() {
    var chairman = given.post("Chairman");
    var treasurer = given.post("Treasurer");
    db.update("UPDATE g_post SET post_order=1-post_order");

    var posts = signIn(given.member("alice")).rpc(PostServiceRpc.class);

    assertThat(posts.listPosts(ListPostsRequest.getDefaultInstance()).getPostsList())
        .containsExactly(
            listed(treasurer, "Treasurer").setOrder(0).build(),
            listed(chairman, "Chairman").setOrder(1).build());
  }

  @Test
  void invalidNamesAreReportedTogetherAndNothingIsSaved() {
    var chairman = given.post("Chairman");
    var posts = signIn(given.admin("alice")).rpc(PostServiceRpc.class);

    var created = refused(() -> posts.createPost(CreatePostRequest.getDefaultInstance()));
    var updated =
        refused(() ->
            posts.updatePost(
                UpdatePostRequest.newBuilder()
                    .setId(chairman.toString())
                    .setVersion(1)
                    .setSvName("<b>")
                    .setEnName("Chair")
                    .setEmailPrefix("a".repeat(21))
                    .build()));

    assertThat(created.code()).isEqualTo("invalid_argument");
    assertThat(created.fields())
        .containsExactly(entry("svName", "Cannot be empty"), entry("enName", "Cannot be empty"));
    assertThat(updated.fields())
        .containsExactly(
            entry("svName", "Cannot have illegal html characters"),
            entry("emailPrefix", "Must be at most 20 characters"));
    assertThat(posts.listPosts(ListPostsRequest.getDefaultInstance()).getPostsList())
        .containsExactly(listed(chairman, "Chairman").build());
  }

  @Test
  void aPostDeletedWhileItsFormWasOpenIsNotFoundAndNotCreatedAgain() {
    var chairman = given.post("Chairman");
    var posts = signIn(given.admin("alice")).rpc(PostServiceRpc.class);
    var form = posts.getPost(GetPostRequest.newBuilder().setId(chairman.toString()).build());
    posts.deletePost(DeletePostRequest.newBuilder().setId(chairman.toString()).build());

    var refused =
        refused(() ->
            posts.updatePost(
                UpdatePostRequest.newBuilder()
                    .setId(form.getId())
                    .setVersion(form.getVersion())
                    .setSvName("Ordförande")
                    .setEnName("Chair")
                    .build()));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("The post was not found.");
    assertThat(posts.listPosts(ListPostsRequest.getDefaultInstance()).getPostsList()).isEmpty();
  }

  @Test
  void unknownPostsAreNotFound() {
    var posts = signIn(given.admin("alice")).rpc(PostServiceRpc.class);

    for (String id : List.of(UUID.randomUUID().toString(), "../admins")) {
      var read = refused(() -> posts.getPost(GetPostRequest.newBuilder().setId(id).build()));
      var deleted =
          refused(() -> posts.deletePost(DeletePostRequest.newBuilder().setId(id).build()));
      assertThat(List.of(read, deleted))
          .allSatisfy(refused -> {
            assertThat(refused.code()).isEqualTo("not_found");
            assertThat(refused.text()).isEqualTo("The post was not found.");
          });
    }
  }

  private static ListedPost.Builder listed(UUID id, String name) {
    return ListedPost.newBuilder().setId(id.toString()).setSvName(name + " (sv)").setEnName(name);
  }

  private static GetPostResponse page(Browser browser, UUID post) {
    return browser
        .rpc(PostServiceRpc.class)
        .getPost(GetPostRequest.newBuilder().setId(post.toString()).build());
  }
}
