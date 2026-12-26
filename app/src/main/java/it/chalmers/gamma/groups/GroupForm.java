package it.chalmers.gamma.groups;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.FieldErrors;
import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Rule;
import it.chalmers.gamma.rpc.v1.GroupFields;
import it.chalmers.gamma.rpc.v1.YearKind;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Reads the form of a group. If something is wrong, it is refused with every problem at once. */
final class GroupForm {

  /** What a group or a super group may be called. */
  static final Rule PRETTY_NAME = Rule.all(Rule.NOT_EMPTY, Rule.NO_HTML, Rule.between(2, 50));

  private static final int LAST_START_YEAR = GroupYears.MAX_YEAR - 1;

  private GroupForm() {}

  static Groups.Details read(GroupFields fields) {
    String name = fields.getName().strip();
    String prettyName = fields.getPrettyName().strip();
    var errors =
        new FieldErrors()
            .check("name", Groups.NAME, name)
            .check("prettyName", PRETTY_NAME, prettyName);
    var years = years(fields, errors);
    var superGroup = Id.read(fields.getSuperGroupId()).map(SuperGroupId::new);
    if (superGroup.isEmpty()) errors.add("superGroupId", "Choose a super group");
    var members = members(fields, errors);
    errors.throwIfAny();
    return new Groups.Details(name, prettyName, years, superGroup.orElseThrow(), members);
  }

  private static Optional<GroupYears> years(GroupFields fields, FieldErrors errors) {
    boolean singleYear = fields.getYearKind() == YearKind.YEAR_KIND_ONE;
    boolean twoYears = fields.getYearKind() == YearKind.YEAR_KIND_TWO;
    if (!singleYear && !twoYears) return Optional.empty();
    int first = fields.getYearStart();
    // The year after the first one must be allowed too.
    if (first < GroupYears.MIN_YEAR || first > LAST_START_YEAR) {
      errors.add(
          "yearStart", "Enter a year between " + GroupYears.MIN_YEAR + " and " + LAST_START_YEAR);
      return Optional.empty();
    }
    return Optional.of(twoYears ? GroupYears.span(first) : GroupYears.single(first));
  }

  private static List<Groups.Member> members(GroupFields fields, FieldErrors errors) {
    var members = new ArrayList<Groups.Member>();
    var seen = new HashSet<List<UUID>>();
    for (int i = 0; i < fields.getMembersCount(); i++) {
      var member = fields.getMembers(i);
      String field = "members[" + i + "]";
      var user = Id.read(member.getUserId());
      var post = Id.read(member.getPostId());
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

  static YearKind yearKind(Optional<GroupYears> years) {
    if (years.isEmpty()) return YearKind.YEAR_KIND_NONE;
    return years.get().end() == null ? YearKind.YEAR_KIND_ONE : YearKind.YEAR_KIND_TWO;
  }
}
