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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SuggestedGroupsTest extends GammaTest {

  private final int thisYear = Year.now(ZoneId.of("Europe/Stockholm")).getValue();

  private UUID digit;
  private GroupsServiceRpc groups;

  @BeforeEach
  void digit() {
    this.digit = this.given.committee("digit");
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
  void aTwoDigitYearStaysShortAndThePrettyNameIsKept() {
    given.group("digit20", "digIT", digit, 2020, null);
    given.group("other10", "other", digit, 2010, null);

    assertThat(suggestion(digit.toString()))
        .isEqualTo(
            SuggestNextGroupResponse.newBuilder()
                .setName("digit" + thisYear % 100)
                .setPrettyName("digIT")
                .setYearKind(YearKind.YEAR_KIND_ONE)
                .setYearStart(thisYear)
                .build());
  }

  @Test
  void bothYearsInTheNameAdvanceTogether() {
    given.group("digit" + thisYear + (thisYear + 1), digit, thisYear, thisYear + 1);

    var suggested = suggestion(digit.toString());

    assertThat(suggested.getName()).isEqualTo("digit" + (thisYear + 1) + (thisYear + 2));
    assertThat(suggested.getYearKind()).isEqualTo(YearKind.YEAR_KIND_TWO);
    assertThat(suggested.getYearStart()).isEqualTo(thisYear + 1);
  }

  @Test
  void aNameWithoutYearsHasNoNextName() {
    given.group("digit", digit, thisYear, thisYear + 1);

    var suggested = suggestion(digit.toString());

    assertThat(suggested.getName()).isEmpty();
    assertThat(suggested.getPrettyName()).isEqualTo("digit");
    assertThat(suggested.getYearKind()).isEqualTo(YearKind.YEAR_KIND_TWO);
    assertThat(suggested.getYearStart()).isEqualTo(thisYear + 1);
  }

  @Test
  void onlyTheNameFollowsAfterAGroupWithoutYears() {
    given.group("digit20", digit, 2020, null);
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
  void nothingIsSuggestedForAnEmptyOrUnknownSuperGroup() {
    given.group("styrit25", given.board("styrit"), 2025, null);

    var empty = SuggestNextGroupResponse.newBuilder().setYearKind(YearKind.YEAR_KIND_NONE).build();
    assertThat(suggestion(digit.toString())).isEqualTo(empty);
    assertThat(suggestion(UUID.randomUUID().toString())).isEqualTo(empty);
  }

  @ParameterizedTest
  @ValueSource(strings = {"digit", "../admins"})
  void aMalformedSuperGroupIsNotFound(String id) {
    var refused = refused(() -> suggestion(id));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("Super group not found");
  }

  private SuggestNextGroupResponse suggestion(String superGroup) {
    return groups.suggestNextGroup(
        SuggestNextGroupRequest.newBuilder().setSuperGroupId(superGroup).build());
  }
}
