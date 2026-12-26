package it.chalmers.gamma.groups;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.FieldErrors;
import it.chalmers.gamma.platform.Rule;
import it.chalmers.gamma.rpc.v1.GroupFields;
import it.chalmers.gamma.rpc.v1.YearKind;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Reads the form of a group. If something is wrong, it is refused with every problem at once. */
final class GroupForm {

  private GroupForm() {}

  static Groups.Details read(GroupFields fields) {
    String name = fields.getName().strip();
    String prettyName = fields.getPrettyName().strip();
    var errors =
        new FieldErrors()
            .check("name", Groups.NAME, name)
            .check("prettyName", Rule.PRETTY_NAME, prettyName);
    var years = years(fields, errors);
    var superGroup = id(fields.getSuperGroupId()).map(SuperGroupId::new);
    if (superGroup.isEmpty()) errors.add("superGroupId", "Choose a super group");
    var members = members(fields, errors);
    errors.throwIfAny();
    return new Groups.Details(name, prettyName, years, superGroup.orElseThrow(), members);
  }

  private static Optional<GroupYears> years(GroupFields fields, FieldErrors errors) {
    boolean one = fields.getYearKind() == YearKind.YEAR_KIND_ONE;
    boolean two = fields.getYearKind() == YearKind.YEAR_KIND_TWO;
    if (!one && !two) return Optional.empty();
    int first = fields.getYearStart();
    // The year after the first one must be allowed too.
    if (first < GroupYears.MIN_YEAR || first >= GroupYears.MAX_YEAR) {
      errors.add(
          "yearStart",
          "Enter a year between " + GroupYears.MIN_YEAR + " and " + (GroupYears.MAX_YEAR - 1));
      return Optional.empty();
    }
    return Optional.of(two ? GroupYears.span(first) : GroupYears.single(first));
  }

  private static List<Groups.Member> members(GroupFields fields, FieldErrors errors) {
    var members = new ArrayList<Groups.Member>();
    var seen = new HashSet<List<UUID>>();
    for (int i = 0; i < fields.getMembersCount(); i++) {
      var member = fields.getMembers(i);
      String field = "members[" + i + "]";
      var user = id(member.getUserId());
      var post = id(member.getPostId());
      String unofficialPostName = member.getUnofficialPostName().strip();
      if (user.isEmpty()) {
        errors.add(field, "Choose a user");
      } else if (post.isEmpty()) {
        errors.add(field, "Choose a post");
      } else if (!seen.add(List.of(user.get(), post.get()))) {
        errors.add(field, "Duplicate user/post entry");
      } else {
        members.add(
            new Groups.Member(new UserId(user.get()), new PostId(post.get()), unofficialPostName));
      }
      errors.check(field + ".unofficialPostName", Groups.UNOFFICIAL_POST_NAME, unofficialPostName);
    }
    return members;
  }

  private static Optional<UUID> id(String text) {
    try {
      return Optional.of(UUID.fromString(text));
    } catch (IllegalArgumentException notChosen) {
      return Optional.empty();
    }
  }

  static YearKind yearKind(@Nullable Integer firstYear, @Nullable Integer secondYear) {
    if (firstYear == null) return YearKind.YEAR_KIND_NONE;
    return secondYear == null ? YearKind.YEAR_KIND_ONE : YearKind.YEAR_KIND_TWO;
  }
}
