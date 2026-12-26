package it.chalmers.gamma.groups;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.SuggestNextGroupRequest;
import it.chalmers.gamma.rpc.v1.SuggestNextGroupResponse;
import it.chalmers.gamma.rpc.v1.YearKind;
import it.chalmers.gamma.testing.GammaTest;
import java.time.Year;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What the form for a new group is filled in with. */
class SuggestedGroupsTest extends GammaTest {

  private final int thisYear = Year.now(ZoneId.of("Europe/Stockholm")).getValue();

  private UUID digit;
  private GroupsServiceRpc groups;

  @BeforeEach
  void digit() {
    this.digit = this.given.superGroup("digit", "committee");
    this.groups = signIn(this.given.admin("alice")).rpc(GroupsServiceRpc.class);
  }

  @Test
  void theNextGroupIsThisYearsAfterTheLatest() {
    given.group("digit" + (thisYear - 2), digit, thisYear - 2, null);
    given.group("digit" + (thisYear - 5), digit, thisYear - 5, null);

    var suggested = suggestion(digit.toString());

    assertThat(suggested.getName()).isEqualTo("digit" + thisYear);
    assertThat(suggested.getPrettyName()).isEqualTo("digit" + (thisYear - 2));
    assertThat(suggested.getYearKind()).isEqualTo(YearKind.YEAR_KIND_ONE);
    assertThat(suggested.getYearStart()).isEqualTo(thisYear);
  }

  @Test
  void theNextGroupIsNextYearsWhenThisYearHasOne() {
    given.group("digit", digit, thisYear, thisYear + 1);

    var suggested = suggestion(digit.toString());

    assertThat(suggested.getName()).as("a name without its years has no next one").isEmpty();
    assertThat(suggested.getPrettyName()).isEqualTo("digit");
    assertThat(suggested.getYearKind()).isEqualTo(YearKind.YEAR_KIND_TWO);
    assertThat(suggested.getYearStart()).isEqualTo(thisYear + 1);
  }

  @Test
  void onlyTheNameFollowsAfterAGroupWithoutYears() {
    given.group("kandidatmiddagen", digit);

    var suggested = suggestion(digit.toString());

    assertThat(suggested)
        .isEqualTo(
            SuggestNextGroupResponse.newBuilder()
                .setPrettyName("kandidatmiddagen")
                .setYearKind(YearKind.YEAR_KIND_NONE)
                .build());
  }

  @Test
  void nothingIsSuggestedForTheFirstGroup() {
    given.group("styrit25", given.superGroup("styrit", "board"), 2025, null);

    var suggested = suggestion(digit.toString());

    assertThat(suggested)
        .isEqualTo(
            SuggestNextGroupResponse.newBuilder().setYearKind(YearKind.YEAR_KIND_NONE).build());
  }

  @Test
  void aMalformedSuperGroupIsNotFound() {
    var refused = refused(() -> suggestion("digit"));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("Super group not found");
  }

  private SuggestNextGroupResponse suggestion(String superGroup) {
    return groups.suggestNextGroup(
        SuggestNextGroupRequest.newBuilder().setSuperGroupId(superGroup).build());
  }
}
