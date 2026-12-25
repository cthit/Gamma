package it.chalmers.gamma.groups;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.CreatePostRequest;
import it.chalmers.gamma.rpc.v1.DeletePostRequest;
import it.chalmers.gamma.rpc.v1.ListPostsRequest;
import it.chalmers.gamma.rpc.v1.PostServiceRpc;
import it.chalmers.gamma.testing.GammaTest;
import org.junit.jupiter.api.Test;

class PostsTest extends GammaTest {

  @Test
  void aPostThatSomeoneHoldsIsNotDeleted() {
    var chairman = given.post("Chairman");
    var alice = given.admin("alice");
    given.membership(
        alice, given.group("digit-25", given.superGroup("digit", "committee")), chairman);
    var posts = signIn(alice).rpc(PostServiceRpc.class);

    var refused =
        refused(() ->
            posts.deletePost(DeletePostRequest.newBuilder().setId(chairman.toString()).build()));

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text())
        .isEqualTo("Members of groups still have this post. Remove them from it first.");
    assertThat(posts.listPosts(ListPostsRequest.getDefaultInstance()).getPostsList()).hasSize(1);
  }

  @Test
  void onlyAdminsCreatePosts() {
    var posts = signIn(given.member("alice")).rpc(PostServiceRpc.class);

    var refused = refused(() -> posts.createPost(CreatePostRequest.getDefaultInstance()));

    assertThat(refused.code()).isEqualTo("permission_denied");
    assertThat(refused.text()).isEqualTo("You are not authorized to view this page.");
  }
}
