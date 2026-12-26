package it.chalmers.gamma.directory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import it.chalmers.gamma.rpc.v1.GetSearchIndexRequest;
import it.chalmers.gamma.rpc.v1.GetSearchIndexResponse;
import it.chalmers.gamma.rpc.v1.SearchGroup;
import it.chalmers.gamma.rpc.v1.SearchMember;
import it.chalmers.gamma.rpc.v1.SearchPerson;
import it.chalmers.gamma.rpc.v1.SearchPost;
import it.chalmers.gamma.rpc.v1.SearchServiceRpc;
import it.chalmers.gamma.rpc.v1.SearchSuperGroup;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Picture;
import java.util.Comparator;
import org.junit.jupiter.api.Test;

class SearchIndexTest extends GammaTest {

  @Test
  void theIndexHasEverythingThatCanBeSearched() {
    var chairman = given.post("Chairman", "ordf");
    var digit = given.superGroup("digIT", "committee");
    var digit24 = given.group("digit24", "digIT", digit, 2024, 2025);
    given.images(digit24, "us.png", "cover.jpg");
    var alice = given.member("alice", "Ali", "Alice", "Andersson");
    given.avatar(alice, "alice.png");
    given.membership(alice, digit24, chairman, "Boss");

    assertThat(index(alice))
        .isEqualTo(
            GetSearchIndexResponse.newBuilder()
                .setMe(alice.id())
                .addPeople(
                    SearchPerson.newBuilder()
                        .setId(alice.id())
                        .setNick("Ali")
                        .setFirstName("Alice")
                        .setLastName("Andersson")
                        .setCid("alice")
                        .setAvatarVersion(Picture.versionOf("alice.png")))
                .addSuperGroups(
                    SearchSuperGroup.newBuilder()
                        .setId(digit.toString())
                        .setName("digIT")
                        .setType("committee")
                        .setTypeLabel("Committees")
                        .setDescription("Description of digit")
                        .addGroups(
                            SearchGroup.newBuilder()
                                .setId(digit24.toString())
                                .setName("digIT 24/25")
                                .setBaseName("digIT")
                                .setYears("24/25")
                                .setYearStart(2024)
                                .setYearEnd(2025)
                                .setAvatarVersion(Picture.versionOf("us.png"))
                                .setBannerVersion(Picture.versionOf("cover.jpg"))
                                .addMembers(
                                    SearchMember.newBuilder()
                                        .setUserId(alice.id())
                                        .setPostId(chairman.toString())
                                        .setUnofficialPostName("Boss"))))
                .addPosts(
                    SearchPost.newBuilder()
                        .setId(chairman.toString())
                        .setSvName("Chairman (sv)")
                        .setEnName("Chairman"))
                .build());
  }

  @Test
  void anAdminAlsoGetsEmailPrefixes() {
    given.post("Chairman", "ordf");
    db.update("UPDATE g_post SET email_prefix=NULL WHERE post_id=?", given.post("Member"));

    var index = index(given.admin("alice"));

    assertThat(index.getAdmin()).isTrue();
    assertThat(index.getPostsList())
        .extracting(SearchPost::getEnName, SearchPost::getEmailPrefix)
        .containsExactly(tuple("Chairman", "ordf"), tuple("Member", ""));
  }

  @Test
  void groupsAreListedNewestFirstAndPostsAndMembersInTheirOrder() {
    var treasurer = given.post("Treasurer");
    var chairman = given.post("Chairman");
    db.update("UPDATE g_post SET post_order=1-post_order");
    var digit = given.superGroup("digIT", "committee");
    given.group("digit22", digit, 2022, null);
    var digit24 = given.group("digit24", digit, 2024, null);
    given.group("digit23", digit, 2023, null);
    var alice = given.member("alice");
    given.membership(alice, digit24, treasurer);
    given.membership(alice, digit24, chairman);
    given.superGroup("empty", "society");

    var index = index(alice);

    var superGroups =
        index.getSuperGroupsList().stream()
            .sorted(Comparator.comparing(SearchSuperGroup::getName))
            .toList();
    assertThat(superGroups.get(0).getGroupsList())
        .extracting(SearchGroup::getName)
        .containsExactly("digit24 24", "digit23 23", "digit22 22");
    assertThat(superGroups.get(0).getGroups(0).getMembersList())
        .extracting(SearchMember::getPostId)
        .containsExactly(chairman.toString(), treasurer.toString());
    assertThat(superGroups.get(1).getGroupsList()).isEmpty();
    assertThat(index.getPostsList())
        .extracting(SearchPost::getEnName)
        .containsExactly("Chairman", "Treasurer");
  }

  private GetSearchIndexResponse index(Person viewer) {
    return signIn(viewer)
        .rpc(SearchServiceRpc.class)
        .getSearchIndex(GetSearchIndexRequest.getDefaultInstance());
  }
}
