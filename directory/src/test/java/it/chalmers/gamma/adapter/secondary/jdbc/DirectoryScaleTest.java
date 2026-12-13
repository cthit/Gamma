package it.chalmers.gamma.adapter.secondary.jdbc;

import static it.chalmers.gamma.adapter.secondary.jdbc.Benchmark.measure;
import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcDirectoryQueries;
import it.chalmers.gamma.app.authentication.*;
import it.chalmers.gamma.app.directory.DirectorySearch;
import it.chalmers.gamma.app.directory.Yearbook;
import it.chalmers.gamma.app.user.domain.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

class DirectoryScaleTest extends PostgresTest {
  private DirectorySearch search;
  private Yearbook yearbook;
  private UUID owner;
  private UUID term;
  private UUID member;
  private UUID chair;

  @Override
  protected void configure() {
    var actors = new TestActor();
    actors.signIn(
        new GammaUser(
            user,
            new Cid("alice"),
            new Nick("alice"),
            new FirstName("Test"),
            new LastName("Person"),
            new AcceptanceYear(2020),
            Language.EN,
            null),
        false);
    context.registerBean(AccessGuard.class, () -> new AccessGuard(actors, null));
    context.register(JdbcDirectoryQueries.class, DirectorySearch.class, Yearbook.class);
  }

  @BeforeEach
  void populate() {
    new ResourceDatabasePopulator(
            new ClassPathResource("fixtures/students.sql"),
            new ClassPathResource("fixtures/directory-history.sql"),
            new ClassPathResource("yearbook-links.sql"))
        .execute(db.getDataSource());
    search = context.getBean(DirectorySearch.class);
    yearbook = context.getBean(Yearbook.class);
    owner =
        db.queryForObject(
            "SELECT super_group_id FROM g_super_group WHERE e_name='parent-1'", UUID.class);
    term =
        db.queryForObject("SELECT group_id FROM g_group WHERE e_name='group-1-2025'", UUID.class);
    chair = db.queryForObject("SELECT post_id FROM g_post WHERE post_order=1", UUID.class);
    member =
        db.queryForObject(
            """
            SELECT user_id FROM g_membership JOIN g_user USING(user_id)
            WHERE NOT locked GROUP BY user_id ORDER BY count(*) DESC,user_id LIMIT 1
            """,
            UUID.class);
  }

  @Test
  void queryCountsStayBoundedAcrossTwentyYearsOfMemberships() {
    var index = withinQueries(5, search::load).index();
    assertEquals(9801, index.people().size());
    assertEquals(2000, index.groups().size());
    assertEquals(110, index.superGroups().size());
    assertEquals(40, index.posts().size());
    var visible =
        db.queryForObject(
            "SELECT count(*) FROM g_membership JOIN g_user USING(user_id) WHERE NOT locked",
            Integer.class);
    assertTrue(visible > 23000 && visible < 24000);
    assertEquals(visible, index.groups().stream().mapToInt(g -> g.members().size()).sum());
    assertEquals(9801, withinQueries(2, yearbook::people).size());
    assertEquals(110, withinQueries(1, yearbook::current).size());
    var edition = withinQueries(2, () -> yearbook.edition(owner));
    assertEquals(10, edition.groups().size());
    assertEquals(10, edition.alumni().getFirst().groups().size());
    assertTrue(withinQueries(1, () -> yearbook.group(term)).orElseThrow().members().size() >= 10);
    assertTrue(withinQueries(1, () -> yearbook.history(member)).memberships().size() > 1);
    assertFalse(withinQueries(1, () -> yearbook.holders(chair)).isEmpty());
  }

  @Test
  @Tag("benchmark")
  void measureDirectoryReads() {
    measure("search", search::load);
    measure("people", yearbook::people);
    measure("current", yearbook::current);
    measure("edition", () -> yearbook.edition(owner));
    measure("group", () -> yearbook.group(term));
    measure("history", () -> yearbook.history(member));
    measure("holders", () -> yearbook.holders(chair));
  }
}
