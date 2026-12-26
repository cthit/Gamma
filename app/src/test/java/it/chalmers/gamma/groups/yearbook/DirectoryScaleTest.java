package it.chalmers.gamma.groups.yearbook;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GetGroupRequest;
import it.chalmers.gamma.rpc.v1.GetGroupsOverviewRequest;
import it.chalmers.gamma.rpc.v1.GetPersonRequest;
import it.chalmers.gamma.rpc.v1.GetPostRequest;
import it.chalmers.gamma.rpc.v1.GetSearchIndexRequest;
import it.chalmers.gamma.rpc.v1.GetSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.ListPeopleRequest;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.PostServiceRpc;
import it.chalmers.gamma.rpc.v1.SearchServiceRpc;
import it.chalmers.gamma.rpc.v1.SuperGroupsServiceRpc;
import it.chalmers.gamma.testing.Browser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 10,000 students, 2,000 groups and 24,000 memberships over twenty years. The number of queries for
 * a page may not depend on what is in the directory, and a page about one thing may not read
 * everything. One query of each budget looks up the account that asks.
 */
class DirectoryScaleTest extends YearbookSetup {

  private Browser browser;

  @BeforeEach
  void twentyYears() throws IOException {
    this.browser = signIn(given.member("alice"));
    try (var script = getClass().getResourceAsStream("/yearbook/twenty-years.sql")) {
      db.execute(new String(script.readAllBytes(), StandardCharsets.UTF_8));
    }
    this.browser.csrf();
  }

  @Test
  void everyPageTakesAFixedNumberOfQueries() {
    var search = this.browser.rpc(SearchServiceRpc.class);
    var people = this.browser.rpc(PeopleServiceRpc.class);
    var groups = this.browser.rpc(GroupsServiceRpc.class);
    var superGroups = this.browser.rpc(SuperGroupsServiceRpc.class);
    var posts = this.browser.rpc(PostServiceRpc.class);
    var aSuperGroup = yearbookRequest();
    var aGroup = groupRequest();
    var theBusiest = personRequest();
    var aCommonPost = postRequest("Position 1");
    int visible =
        db.queryForObject(
            "SELECT count(*) FROM g_membership JOIN g_user USING(user_id) WHERE NOT locked",
            Integer.class);
    var index =
        withinQueries(6, () -> search.getSearchIndex(GetSearchIndexRequest.getDefaultInstance()));
    assertThat(index.getPeopleCount()).isEqualTo(9801);
    assertThat(index.getSuperGroupsCount()).isEqualTo(110);
    assertThat(index.getPostsCount()).isEqualTo(40);
    assertThat(index.getSuperGroupsList().stream().mapToInt(group -> group.getGroupsCount()).sum())
        .isEqualTo(2000);
    assertThat(
            index.getSuperGroupsList().stream()
                .flatMap(superGroup -> superGroup.getGroupsList().stream())
                .mapToInt(group -> group.getMembersCount())
                .sum())
        .isEqualTo(visible)
        .isBetween(23_000, 24_000);

    var list = withinQueries(3, () -> people.listPeople(ListPeopleRequest.getDefaultInstance()));
    assertThat(list.getPeopleCount()).isEqualTo(9801);

    var overview =
        withinQueries(
            4, () -> groups.getGroupsOverview(GetGroupsOverviewRequest.getDefaultInstance()));
    assertThat(overview.getSuperGroupsCount()).isEqualTo(110);

    var yearbook = withinQueries(4, () -> superGroups.getSuperGroup(aSuperGroup));
    assertThat(yearbook.getGroupsCount()).isEqualTo(10);
    assertThat(yearbook.getAlumni(0).getGroupsCount()).isEqualTo(10);

    var group = withinQueries(2, () -> groups.getGroup(aGroup));
    assertThat(group.getGroup().getMembersCount()).isBetween(10, 12);

    var person = withinQueries(3, () -> people.getPerson(theBusiest));
    assertThat(person.getMembershipsCount()).isGreaterThan(1);

    var post = withinQueries(4, () -> posts.getPost(aCommonPost));
    assertThat(post.getHoldersCount()).isEqualTo(110);
  }

  @Test
  void thePageOfAGroupOrARarePostDoesNotReadTheWholeDirectory() {
    var webmaster = given.post("Webmaster");
    db.update(
        """
        UPDATE g_membership SET post_id=? WHERE (user_id,group_id,post_id) IN
          (SELECT user_id,group_id,post_id FROM g_membership ORDER BY user_id,group_id,post_id LIMIT 3)
        """,
        webmaster);
    db.execute("ANALYZE");
    var groups = this.browser.rpc(GroupsServiceRpc.class);
    var posts = this.browser.rpc(PostServiceRpc.class);
    var people = this.browser.rpc(PeopleServiceRpc.class);

    var aGroup = groupRequest();
    var aRarePost = postRequest("Webmaster");

    assertThat(pagesRead(() -> groups.getGroup(aGroup))).isLessThan(200);
    assertThat(pagesRead(() -> posts.getPost(aRarePost))).isLessThan(350);
  }

  /** The person with the most groups. */
  private GetPersonRequest personRequest() {
    var id =
        db.queryForObject(
            """
            SELECT user_id FROM g_membership JOIN g_user USING(user_id)
            WHERE NOT locked GROUP BY user_id ORDER BY count(*) DESC,user_id LIMIT 1
            """,
            UUID.class);
    return GetPersonRequest.newBuilder().setId(id.toString()).build();
  }

  /** How much of the tables PostgreSQL looked at. Without the indexes it is 390 and 650 pages. */
  private long pagesRead(Supplier<?> page) {
    withinQueries(100, page::get);
    return db.queryForObject(
        """
        SELECT sum(shared_blks_hit+shared_blks_read)::bigint FROM measurements.pg_stat_statements
        WHERE query LIKE '%g_membership%' OR query LIKE '%g_group %'
        """,
        Long.class);
  }

  private GetSuperGroupRequest yearbookRequest() {
    return GetSuperGroupRequest.newBuilder()
        .setId(id("SELECT super_group_id FROM g_super_group WHERE e_name=?", "parent-1"))
        .build();
  }

  private GetGroupRequest groupRequest() {
    return GetGroupRequest.newBuilder()
        .setId(id("SELECT group_id FROM g_group WHERE e_name=?", "group-1-2025"))
        .build();
  }

  private GetPostRequest postRequest(String name) {
    return GetPostRequest.newBuilder()
        .setId(id("SELECT post_id FROM g_post JOIN g_text ON text_id=post_name WHERE en=?", name))
        .build();
  }

  private String id(String query, String name) {
    return db.queryForObject(query, UUID.class, name).toString();
  }
}
