package it.chalmers.gamma.adapter.primary.rpc.groups;

import it.chalmers.gamma.adapter.primary.rpc.FieldErrors;
import it.chalmers.gamma.app.common.PrettyName.PrettyNameValidator;
import it.chalmers.gamma.app.group.GroupFacade;
import it.chalmers.gamma.app.group.domain.GroupYears;
import it.chalmers.gamma.app.group.domain.UnofficialPostName.UnofficialPostNameValidator;
import it.chalmers.gamma.app.user.domain.Name.NameValidator;
import it.chalmers.gamma.rpc.v1.GroupFields;
import it.chalmers.gamma.rpc.v1.MemberFields;
import it.chalmers.gamma.rpc.v1.YearKind;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The create and edit forms of a group, checked like the old forms: the names, the year, a super
 * group, and no person twice on the same post. Field names are those of the web interface's form.
 */
record GroupForm(
    String name,
    String prettyName,
    YearKind yearKind,
    Integer yearStart,
    UUID superGroupId,
    List<GroupFacade.ShallowMember> members,
    FieldErrors errors) {

  static GroupForm of(GroupFields fields) {
    FieldErrors errors = new FieldErrors();

    String name = fields.getName().strip();
    String prettyName = fields.getPrettyName().strip();
    errors.check("name", new NameValidator(), name);
    errors.check("prettyName", new PrettyNameValidator(), prettyName);

    YearKind kind =
        switch (fields.getYearKind()) {
          case YEAR_KIND_ONE, YEAR_KIND_TWO -> fields.getYearKind();
          default -> YearKind.YEAR_KIND_NONE;
        };
    Integer yearStart = fields.hasYearStart() ? fields.getYearStart() : null;
    if (kind != YearKind.YEAR_KIND_NONE
        && (yearStart == null
            || yearStart < GroupYears.MIN_YEAR
            || yearStart >= GroupYears.MAX_YEAR)) {
      errors.add(
          "yearStart",
          "Enter a year between " + GroupYears.MIN_YEAR + " and " + (GroupYears.MAX_YEAR - 1));
    }

    UUID superGroupId = GroupsSupport.parseId(fields.getSuperGroupId()).orElse(null);
    if (superGroupId == null) {
      errors.add("superGroupId", "Choose a super group");
    }

    List<GroupFacade.ShallowMember> members = new ArrayList<>();
    Set<List<UUID>> seen = new HashSet<>();
    for (int i = 0; i < fields.getMembersCount(); i++) {
      MemberFields member = fields.getMembers(i);
      String field = "members[" + i + "]";
      UUID userId = GroupsSupport.parseId(member.getUserId()).orElse(null);
      UUID postId = GroupsSupport.parseId(member.getPostId()).orElse(null);
      String unofficialPostName = GroupsSupport.trimToNull(member.getUnofficialPostName());
      if (userId == null) {
        errors.add(field, "Choose a user");
      } else if (postId == null) {
        errors.add(field, "Choose a post");
      } else if (!seen.add(List.of(userId, postId))) {
        errors.add(field, "Duplicate user/post entry");
      }
      errors.check(
          field + ".unofficialPostName", new UnofficialPostNameValidator(), unofficialPostName);
      members.add(new GroupFacade.ShallowMember(userId, postId, unofficialPostName));
    }

    return new GroupForm(name, prettyName, kind, yearStart, superGroupId, members, errors);
  }

  /** The first year to store, or null when the group has no year. */
  Integer startYear() {
    return this.yearKind == YearKind.YEAR_KIND_NONE ? null : this.yearStart;
  }

  /** The second year to store, or null when the group has one year or none. */
  Integer endYear() {
    return this.yearKind == YearKind.YEAR_KIND_TWO ? this.yearStart + 1 : null;
  }

  static YearKind kindOf(Integer yearStart, Integer yearEnd) {
    if (yearStart == null) {
      return YearKind.YEAR_KIND_NONE;
    }
    return yearEnd == null ? YearKind.YEAR_KIND_ONE : YearKind.YEAR_KIND_TWO;
  }
}
