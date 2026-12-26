package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.superGroupFields;
import static it.chalmers.gamma.groups.Requests.update;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AlumniDecision;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.ReviewAlumniSuggestionRequest;
import it.chalmers.gamma.rpc.v1.SuperGroupsServiceRpc;
import it.chalmers.gamma.testing.GammaTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class YearbookLockOrderTest extends GammaTest {
  private static final UUID FIRST = new UUID(0, 1);
  private static final UUID SECOND = new UUID(0, 2);

  private SuperGroupsServiceRpc admin;

  @BeforeEach
  void signInAsAdmin() {
    this.admin = signIn(given.admin("admin")).rpc(SuperGroupsServiceRpc.class);
  }

  @Test
  void linkingToAnEarlierGroupWhileAnAuthorityChecksBothGroups() {
    given.superGroup(FIRST, "digit", "committee");
    given.superGroup(SECOND, "didit", "alumni");

    whileAnAuthorityChecksBothGroups(() ->
        this.admin.updateSuperGroup(
            update(SECOND, 1, superGroupFields("didit", "alumni").setAlumniOf(FIRST.toString()))));

    assertThat(linkedAlumni()).isOne();
  }

  @Test
  void acceptingASuggestionWhileAnAuthorityChecksBothGroups() {
    given.superGroup(FIRST, "digit", "committee");
    given.superGroup(SECOND, "didit", "alumni");
    given.group("digit-25", "digit", SECOND, 2025, null);
    var connect =
        ReviewAlumniSuggestionRequest.newBuilder()
            .setAlumniId(SECOND.toString())
            .setVersion(1)
            .setCurrentId(FIRST.toString())
            .setCurrentVersion(1)
            .setDecision(AlumniDecision.ALUMNI_DECISION_CONNECT)
            .build();

    whileAnAuthorityChecksBothGroups(() -> this.admin.reviewAlumniSuggestion(connect));

    assertThat(linkedAlumni()).isOne();
  }

  @Test
  void removingALinkWhileAnAuthorityChecksBothGroups() {
    link(SECOND, FIRST);

    whileAnAuthorityChecksBothGroups(() ->
        this.admin.updateSuperGroup(
            update(SECOND, 1, superGroupFields("didit", "alumni").setAlumniOf(""))));

    assertThat(linkedAlumni()).isZero();
  }

  @Test
  void deletingTheAlumniGroupWhileAnAuthorityChecksBothGroups() {
    link(SECOND, FIRST);

    whileAnAuthorityChecksBothGroups(this::deleteSecond);

    assertThat(count("g_super_group")).isOne();
  }

  @Test
  void deletingTheCurrentGroupWhileAnAuthorityChecksBothGroups() {
    link(FIRST, SECOND);

    whileAnAuthorityChecksBothGroups(this::deleteSecond);

    assertThat(count("g_super_group")).isOne();
    assertThat(linkedAlumni()).isZero();
  }

  private void link(UUID alumni, UUID current) {
    given.superGroup(current, "digit", "committee");
    given.superGroup(alumni, "didit", "alumni");
    db.update("UPDATE g_super_group SET alumni_of=? WHERE super_group_id=?", current, alumni);
  }

  private void deleteSecond() {
    this.admin.deleteSuperGroup(
        DeleteSuperGroupRequest.newBuilder().setId(SECOND.toString()).build());
  }

  private int linkedAlumni() {
    return count("g_super_group WHERE alumni_of IS NOT NULL");
  }

  private void whileAnAuthorityChecksBothGroups(Runnable change) {
    String reference = "SELECT 1 FROM g_super_group WHERE super_group_id=? FOR KEY SHARE";
    hold(reference, FIRST)
        .during(change, other -> other.queryForObject(reference, Integer.class, SECOND));
  }
}
