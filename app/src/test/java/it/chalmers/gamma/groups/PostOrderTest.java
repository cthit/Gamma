package it.chalmers.gamma.groups;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.CreatePostRequest;
import it.chalmers.gamma.rpc.v1.CreatePostResponse;
import it.chalmers.gamma.rpc.v1.DeletePostRequest;
import it.chalmers.gamma.rpc.v1.ListPostsRequest;
import it.chalmers.gamma.rpc.v1.ListedPost;
import it.chalmers.gamma.rpc.v1.PostServiceRpc;
import it.chalmers.gamma.rpc.v1.SetPostOrderRequest;
import it.chalmers.gamma.rpc.v1.SetPostOrderResponse;
import it.chalmers.gamma.rpc.v1.UpdatePostRequest;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PostOrderTest extends GammaTest {

  private Person alice;
  private UUID chairman;
  private UUID cashier;
  private UUID secretary;
  private PostServiceRpc posts;

  @BeforeEach
  void threePosts() {
    this.alice = this.given.admin("alice");
    this.chairman = this.given.post("Chairman");
    this.cashier = this.given.post("Cashier");
    this.secretary = this.given.post("Secretary");
    this.posts = signIn(this.alice).rpc(PostServiceRpc.class);
  }

  @Test
  void aNewOrderIsSavedAndLeavesTheVersionsOfThePosts() {
    order(List.of(secretary, chairman, cashier), List.of(chairman, cashier, secretary));

    assertThat(shown()).containsExactly("0 Secretary", "1 Chairman", "2 Cashier");
    assertThat(db.queryForList("SELECT DISTINCT version FROM g_post", Integer.class))
        .containsExactly(1);
  }

  @Test
  void anEditOpenedBeforeTheOrderChangedIsStillSavedAndKeepsTheNewPlace() {
    order(List.of(secretary, chairman, cashier), List.of());

    posts.updatePost(
        UpdatePostRequest.newBuilder()
            .setId(secretary.toString())
            .setVersion(1)
            .setSvName("Sekreterare")
            .setEnName("Clerk")
            .build());

    assertThat(shown()).containsExactly("0 Clerk", "1 Chairman", "2 Cashier");
  }

  @Test
  void anOrderChangedSinceThePageWasLoadedIsKept() {
    order(List.of(secretary, chairman, cashier), List.of());

    var refused =
        refused(() ->
            order(List.of(cashier, chairman, secretary), List.of(chairman, cashier, secretary)));

    assertPostsHaveChanged(refused);
    assertThat(shown()).containsExactly("0 Secretary", "1 Chairman", "2 Cashier");
  }

  @Test
  void anOrderWithoutTheLoadedOneIsAccepted() {
    order(List.of(secretary, chairman, cashier), List.of());

    order(List.of(cashier, chairman, secretary), List.of());

    assertThat(shown()).containsExactly("0 Cashier", "1 Chairman", "2 Secretary");
  }

  @Test
  void anOrderHasEveryPostExactlyOnce() {
    var unknown = UUID.randomUUID();
    var missing = List.of(chairman, cashier);
    var repeated = List.of(chairman, cashier, cashier);
    var tooMany = List.of(chairman, cashier, secretary, secretary);
    var exchanged = List.of(chairman, cashier, unknown);
    var added = List.of(chairman, cashier, secretary, unknown);

    for (var order : List.of(missing, repeated, tooMany, exchanged, added)) {
      assertPostsHaveChanged(refused(() -> order(order, List.of())));
    }

    assertThat(shown()).containsExactly("0 Chairman", "1 Cashier", "2 Secretary");
  }

  @Test
  void aMalformedPostIsNotFound() {
    var refused =
        refused(
            () -> posts.setPostOrder(SetPostOrderRequest.newBuilder().addIds("chairman").build()));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("The post was not found.");
  }

  @Test
  void deletingAPostClosesTheGapsInTheOrder() {
    db.update("UPDATE g_post SET post_order=5 WHERE post_id=?", secretary);

    posts.deletePost(DeletePostRequest.newBuilder().setId(cashier.toString()).build());

    assertThat(shown()).containsExactly("0 Chairman", "1 Secretary");
  }

  @Test
  void aPostIsNotDeletedIfTheGapCannotBeClosed() {
    try (var _ = failing("UPDATE ON g_post")) {
      var refused =
          refused(() ->
              posts.deletePost(DeletePostRequest.newBuilder().setId(cashier.toString()).build()));

      assertThat(refused.code()).isEqualTo("internal");
    }

    assertThat(shown()).containsExactly("0 Chairman", "1 Cashier", "2 Secretary");
  }

  @Test
  void creatingAPostClosesTheGapsInTheOrder() {
    db.update("UPDATE g_post SET post_order=5 WHERE post_id=?", secretary);

    create("Clerk");

    assertThat(shown()).containsExactly("0 Chairman", "1 Cashier", "2 Secretary", "3 Clerk");
  }

  @Test
  void postsWithTheSamePlaceAreOrderedByTheirId() {
    db.update("UPDATE g_post SET post_order=0");

    create("Clerk");

    assertThat(db.queryForList("SELECT post_order FROM g_post ORDER BY post_order", Integer.class))
        .containsExactly(0, 1, 2, 3);
    assertThat(
            db.queryForList(
                "SELECT post_id FROM g_post WHERE post_order<3 ORDER BY post_order", UUID.class))
        .isEqualTo(
            db.queryForList(
                """
                SELECT post_id FROM g_post JOIN g_text ON text_id=post_name
                WHERE en<>'Clerk' ORDER BY post_id
                """,
                UUID.class));
  }

  @Test
  void postsCreatedAtTheSameTimeGetDifferentPlaces() {
    try (var lock = hold("LOCK TABLE g_post IN SHARE MODE")) {
      var created = new ArrayList<Background<CreatePostResponse>>();
      for (int i = 0; i < 6; i++) {
        String name = "New " + i;
        var admin = signIn(alice).rpc(PostServiceRpc.class);
        created.add(lock.next(() -> admin.createPost(named(name))));
      }
      lock.commit();
      created.forEach(Background::answer);
    }

    assertThat(db.queryForList("SELECT post_order FROM g_post ORDER BY post_order", Integer.class))
        .isEqualTo(IntStream.range(0, 9).boxed().toList());
  }

  @Test
  void anOrderSentWhileAPostIsCreatedIsRefused() {
    db.update("UPDATE g_post SET post_order=5 WHERE post_id=?", secretary);
    var other = signIn(alice).rpc(PostServiceRpc.class);

    var calls =
        hold("SELECT 1 FROM g_post WHERE post_id=? FOR UPDATE", secretary)
            .inOrder(
                () -> other.createPost(named("Clerk")),
                () ->
                    order(
                        List.of(secretary, cashier, chairman),
                        List.of(chairman, cashier, secretary)));

    calls.getFirst().answer();
    assertPostsHaveChanged(refused(calls.getLast()::answer));
    assertThat(shown()).containsExactly("0 Chairman", "1 Cashier", "2 Secretary", "3 Clerk");
  }

  @Test
  void aPostDeletedWhileTheOrderChangesLeavesNoGap() {
    var other = signIn(alice).rpc(PostServiceRpc.class);

    var calls =
        hold("SELECT 1 FROM g_post WHERE post_id=? FOR UPDATE", secretary)
            .inOrder(
                () ->
                    order(
                        List.of(secretary, chairman, cashier),
                        List.of(chairman, cashier, secretary)),
                () ->
                    other.deletePost(
                        DeletePostRequest.newBuilder().setId(chairman.toString()).build()));

    calls.forEach(Background::answer);
    assertThat(shown()).containsExactly("0 Secretary", "1 Cashier");
  }

  private String nameAndPlace(ListedPost post) {
    return post.getOrder() + " " + post.getEnName();
  }

  private List<String> shown() {
    return posts.listPosts(ListPostsRequest.getDefaultInstance()).getPostsList().stream()
        .map(this::nameAndPlace)
        .toList();
  }

  private void create(String name) {
    posts.createPost(named(name));
  }

  private static CreatePostRequest named(String name) {
    return CreatePostRequest.newBuilder().setSvName(name).setEnName(name).build();
  }

  private SetPostOrderResponse order(List<UUID> ids, List<UUID> loaded) {
    return posts.setPostOrder(
        SetPostOrderRequest.newBuilder()
            .addAllIds(ids.stream().map(UUID::toString).toList())
            .addAllLoadedIds(loaded.stream().map(UUID::toString).toList())
            .build());
  }

  private static void assertPostsHaveChanged(Refused refused) {
    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo("The posts have changed. Reload the page and try again.");
  }
}
