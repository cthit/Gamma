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
import org.junit.jupiter.api.Test;

/** What the form for a new group is filled in with. */
class NextGroupSuggestionTest extends GammaTest {

  private final int year = Year.now(ZoneId.of("Europe/Stockholm")).getValue();

  @Test
  void theLatestGroupIsContinuedThisYear() {
    var digit = given.superGroup("digIT", "committee");
    given.group("digit20", "digIT", digit, 2020, null);
    given.group("other10", "other", digit, 2010, null);

    assertThat(suggestion(digit.toString()))
        .isEqualTo(
            SuggestNextGroupResponse.newBuilder()
                .setName("digit" + this.year % 100)
                .setPrettyName("digIT")
                .setYearKind(YearKind.YEAR_KIND_ONE)
                .setYearStart(this.year)
                .build());
  }

  @Test
  void whenThisYearHasAGroupTheNextYearIsSuggested() {
    var digit = given.superGroup("digIT", "committee");
    given.group("digit" + this.year + (this.year + 1), digit, this.year, this.year + 1);

    var suggestion = suggestion(digit.toString());

    assertThat(suggestion.getName()).isEqualTo("digit" + (this.year + 1) + (this.year + 2));
    assertThat(suggestion.getYearKind()).isEqualTo(YearKind.YEAR_KIND_TWO);
    assertThat(suggestion.getYearStart()).isEqualTo(this.year + 1);
  }

  @Test
  void afterAGroupWithoutYearsOnlyTheNameIsSuggested() {
    var digit = given.superGroup("digIT", "committee");
    given.group("digit20", digit, 2020, null);
    given.group("kandidatmiddagen", digit);

    assertThat(suggestion(digit.toString()))
        .isEqualTo(
            SuggestNextGroupResponse.newBuilder()
                .setPrettyName("kandidatmiddagen")
                .setYearKind(YearKind.YEAR_KIND_NONE)
                .build());
  }

  @Test
  void aSuperGroupWithoutGroupsOrThatIsUnknownHasNothingToContinue() {
    var nothing =
        SuggestNextGroupResponse.newBuilder().setYearKind(YearKind.YEAR_KIND_NONE).build();

    assertThat(suggestion(given.superGroup("digIT", "committee").toString())).isEqualTo(nothing);
    assertThat(suggestion(UUID.randomUUID().toString())).isEqualTo(nothing);
    var refused = refused(() -> suggestion("../admins"));
    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("Super group not found");
  }

  private SuggestNextGroupResponse suggestion(String superGroup) {
    return signIn(given.admin("admin" + (char) ('a' + this.admins++)))
        .rpc(GroupsServiceRpc.class)
        .suggestNextGroup(SuggestNextGroupRequest.newBuilder().setSuperGroupId(superGroup).build());
  }

  private int admins;
}
