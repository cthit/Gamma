package it.chalmers.gamma.adapter.primary.api.v2;

import it.chalmers.gamma.app.directory.ApiDirectoryQueries;
import it.chalmers.gamma.app.directory.GroupSummary;
import it.chalmers.gamma.app.directory.PostSummary;
import it.chalmers.gamma.app.directory.RosterEntry;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.app.user.PublicProfile;
import java.util.List;
import java.util.UUID;

public final class ApiV2Dtos {
  private ApiV2Dtos() {}

  public record User(
      UUID id,
      String cid,
      String nick,
      String firstName,
      String lastName,
      int acceptanceYear,
      String avatarUrl) {
    public static User from(PublicProfile user) {
      return new User(
          user.id(),
          user.cid(),
          user.nick(),
          user.firstName(),
          user.lastName(),
          user.acceptanceYear(),
          "/images/user/avatar/" + user.id() + "?v=" + user.avatarVersion());
    }
  }

  public record Post(UUID id, String nameSv, String nameEn, String emailPrefix, int order) {
    public static Post from(PostSummary post) {
      return new Post(post.id(), post.svName(), post.enName(), post.emailPrefix(), post.order());
    }
  }

  public record SuperGroupRef(UUID id, String name, String prettyName, String type) {
    public static SuperGroupRef from(SuperGroupSummary superGroup) {
      return new SuperGroupRef(
          superGroup.id(), superGroup.name(), superGroup.prettyName(), superGroup.type());
    }
  }

  public record SuperGroup(
      UUID id,
      String name,
      String prettyName,
      String type,
      String descriptionSv,
      String descriptionEn,
      UUID alumniOf,
      String avatarUrl,
      String bannerUrl) {
    public static SuperGroup from(ApiDirectoryQueries.SuperGroupView view) {
      return from(view.summary(), view.alumniOf());
    }

    public static SuperGroup from(SuperGroupSummary summary, UUID alumniOf) {
      return new SuperGroup(
          summary.id(),
          summary.name(),
          summary.prettyName(),
          summary.type(),
          summary.svDescription(),
          summary.enDescription(),
          alumniOf,
          "/images/super-group/avatar/" + summary.id(),
          "/images/super-group/banner/" + summary.id());
    }
  }

  public record GroupRef(
      UUID id, String name, String prettyName, Integer yearStart, Integer yearEnd, boolean active) {
    public static GroupRef from(GroupSummary group, boolean active) {
      return new GroupRef(
          group.id(), group.name(), group.prettyName(), group.yearStart(), group.yearEnd(), active);
    }
  }

  public record Group(
      UUID id,
      String name,
      String prettyName,
      String baseName,
      Integer yearStart,
      Integer yearEnd,
      boolean active,
      SuperGroupRef superGroup,
      String avatarUrl,
      String bannerUrl) {
    public static Group from(ApiDirectoryQueries.GroupView view) {
      return from(view.summary(), view.active());
    }

    public static Group from(GroupSummary g, boolean active) {
      return new Group(
          g.id(),
          g.name(),
          g.prettyName(),
          g.baseName(),
          g.yearStart(),
          g.yearEnd(),
          active,
          SuperGroupRef.from(g.superGroup()),
          "/images/group/avatar/" + g.id() + "?v=" + g.avatarVersion(),
          "/images/group/banner/" + g.id() + "?v=" + g.bannerVersion());
    }
  }

  public record GroupMember(User user, Post post, String unofficialPostName) {
    public static GroupMember from(RosterEntry entry) {
      return new GroupMember(
          User.from(entry.user()), Post.from(entry.post()), entry.unofficialPostName());
    }
  }

  public record UserMembership(Group group, Post post, String unofficialPostName) {
    public static UserMembership from(ApiDirectoryQueries.Membership membership) {
      return new UserMembership(
          Group.from(membership.group(), membership.active()),
          Post.from(membership.post()),
          membership.unofficialPostName());
    }
  }

  public record SuperGroupMember(GroupRef group, User user, Post post, String unofficialPostName) {
    public static SuperGroupMember from(ApiDirectoryQueries.SuperGroupMemberView view) {
      return new SuperGroupMember(
          GroupRef.from(view.group(), view.active()),
          User.from(view.member().user()),
          Post.from(view.member().post()),
          view.member().unofficialPostName());
    }
  }

  public record TreeGroup(
      UUID id,
      String name,
      String prettyName,
      Integer yearStart,
      Integer yearEnd,
      boolean active,
      String avatarUrl,
      String bannerUrl,
      List<GroupMember> members) {
    public static TreeGroup from(ApiDirectoryQueries.TreeGroupView view) {
      GroupSummary g = view.group();
      return new TreeGroup(
          g.id(),
          g.name(),
          g.prettyName(),
          g.yearStart(),
          g.yearEnd(),
          view.active(),
          "/images/group/avatar/" + g.id() + "?v=" + g.avatarVersion(),
          "/images/group/banner/" + g.id() + "?v=" + g.bannerVersion(),
          view.members().stream().map(GroupMember::from).toList());
    }
  }

  public record SuperGroupTree(
      SuperGroup superGroup, boolean hasAvatar, boolean hasBanner, List<TreeGroup> groups) {
    public static SuperGroupTree from(ApiDirectoryQueries.SuperGroupTreeView view) {
      return new SuperGroupTree(
          SuperGroup.from(view.superGroup()),
          view.hasAvatar(),
          view.hasBanner(),
          view.groups().stream().map(TreeGroup::from).toList());
    }
  }
}
