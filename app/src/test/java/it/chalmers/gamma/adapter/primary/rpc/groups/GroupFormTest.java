package it.chalmers.gamma.adapter.primary.rpc.groups;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.rpc.v1.FieldViolation;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import it.chalmers.gamma.rpc.v1.GroupFields;
import it.chalmers.gamma.rpc.v1.MemberFields;
import it.chalmers.gamma.rpc.v1.YearKind;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class GroupFormTest {

  private static final String SUPER_GROUP = UUID.randomUUID().toString();
  private static final String USER = UUID.randomUUID().toString();
  private static final String POST = UUID.randomUUID().toString();

  private static GroupFields.Builder valid() {
    return GroupFields.newBuilder()
        .setName("digit25")
        .setPrettyName("digIT")
        .setYearKind(YearKind.YEAR_KIND_ONE)
        .setYearStart(2025)
        .setSuperGroupId(SUPER_GROUP);
  }

  private static Map<String, String> errors(GroupFields.Builder fields) {
    GroupForm form = GroupForm.of(fields.build());
    if (form.errors().isEmpty()) {
      return Map.of();
    }
    RpcException error = assertThrows(RpcException.class, () -> form.errors().throwIfAny());
    assertEquals(RpcCode.INVALID_ARGUMENT, error.code());
    return ((FieldViolations) error.details().getFirst())
        .getViolationsList().stream()
            .collect(Collectors.toMap(FieldViolation::getField, FieldViolation::getMessage));
  }

  @Test
  void aValidFormHasNoErrorsAndTrimsItsNames() {
    GroupForm form = GroupForm.of(valid().setName(" digit25 ").setPrettyName(" digIT ").build());
    assertTrue(form.errors().isEmpty());
    assertEquals("digit25", form.name());
    assertEquals("digIT", form.prettyName());
    assertEquals(UUID.fromString(SUPER_GROUP), form.superGroupId());
    assertEquals(2025, form.startYear());
    assertNull(form.endYear());
  }

  @Test
  void namesAreCheckedLikeTheDomainDoes() {
    Map<String, String> errors = errors(valid().setName("Not Valid").setPrettyName("<b>"));
    assertTrue(errors.containsKey("name"));
    assertTrue(errors.containsKey("prettyName"));
  }

  @Test
  void aYearIsNeededUnlessTheGroupHasNone() {
    assertEquals(
        "Enter a year between 1990 and 2199", errors(valid().clearYearStart()).get("yearStart"));
    assertTrue(errors(valid().setYearStart(1989)).containsKey("yearStart"));
    assertTrue(errors(valid().setYearStart(2200)).containsKey("yearStart"));
    assertEquals(Map.of(), errors(valid().setYearKind(YearKind.YEAR_KIND_NONE).setYearStart(1)));
  }

  @Test
  void twoYearsEndTheYearAfterAndNoYearsStoreNone() {
    GroupForm two = GroupForm.of(valid().setYearKind(YearKind.YEAR_KIND_TWO).build());
    assertEquals(2025, two.startYear());
    assertEquals(2026, two.endYear());

    GroupForm none = GroupForm.of(valid().setYearKind(YearKind.YEAR_KIND_UNSPECIFIED).build());
    assertEquals(YearKind.YEAR_KIND_NONE, none.yearKind());
    assertNull(none.startYear());
    assertNull(none.endYear());
  }

  @Test
  void aSuperGroupMustBeChosen() {
    assertEquals("Choose a super group", errors(valid().setSuperGroupId("")).get("superGroupId"));
  }

  @Test
  void thePersonOnAPostIsOnlyListedOnce() {
    MemberFields member = MemberFields.newBuilder().setUserId(USER).setPostId(POST).build();
    Map<String, String> errors = errors(valid().addMembers(member).addMembers(member));
    assertEquals(Map.of("members[1]", "Duplicate user/post entry"), errors);
  }

  @Test
  void membersNeedAUserAndAPost() {
    Map<String, String> errors =
        errors(
            valid()
                .addMembers(MemberFields.newBuilder().setPostId(POST))
                .addMembers(MemberFields.newBuilder().setUserId(USER)));
    assertEquals("Choose a user", errors.get("members[0]"));
    assertEquals("Choose a post", errors.get("members[1]"));
  }

  @Test
  void unofficialPostNamesAreCheckedAndAnEmptyOneIsNone() {
    GroupForm form =
        GroupForm.of(
            valid()
                .addMembers(
                    MemberFields.newBuilder()
                        .setUserId(USER)
                        .setPostId(POST)
                        .setUnofficialPostName("  "))
                .build());
    assertTrue(form.errors().isEmpty());
    assertNull(form.members().getFirst().unofficialPostName());

    Map<String, String> errors =
        errors(
            valid()
                .addMembers(
                    MemberFields.newBuilder()
                        .setUserId(USER)
                        .setPostId(POST)
                        .setUnofficialPostName("<script>")));
    assertTrue(errors.containsKey("members[0].unofficialPostName"));
  }
}
