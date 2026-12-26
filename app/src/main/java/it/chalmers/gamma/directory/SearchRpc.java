package it.chalmers.gamma.directory;

import static java.util.stream.Collectors.groupingBy;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.groups.GroupSummary;
import it.chalmers.gamma.groups.Groups;
import it.chalmers.gamma.groups.Post;
import it.chalmers.gamma.groups.Posts;
import it.chalmers.gamma.groups.SuperGroupSummary;
import it.chalmers.gamma.groups.SuperGroupTypes;
import it.chalmers.gamma.groups.SuperGroups;
import it.chalmers.gamma.groups.Yearbook;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.GetSearchIndexRequest;
import it.chalmers.gamma.rpc.v1.GetSearchIndexResponse;
import it.chalmers.gamma.rpc.v1.SearchGroup;
import it.chalmers.gamma.rpc.v1.SearchMember;
import it.chalmers.gamma.rpc.v1.SearchPerson;
import it.chalmers.gamma.rpc.v1.SearchPost;
import it.chalmers.gamma.rpc.v1.SearchServiceRpc;
import it.chalmers.gamma.rpc.v1.SearchSuperGroup;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Everything that can be found by searching. The browser gets all of it at once, and searches in it
 * by itself.
 */
@Component
@Allow(Who.MEMBER)
public class SearchRpc implements SearchServiceRpc {

  private final Yearbook yearbook;
  private final Groups groups;
  private final SuperGroups superGroups;
  private final Posts posts;

  SearchRpc(Yearbook yearbook, Groups groups, SuperGroups superGroups, Posts posts) {
    this.yearbook = yearbook;
    this.groups = groups;
    this.superGroups = superGroups;
    this.posts = posts;
  }

  @Override
  public GetSearchIndexResponse getSearchIndex(GetSearchIndexRequest request) {
    var groups = this.groups.list().stream().collect(groupingBy(group -> group.superGroup().id()));
    var members =
        this.yearbook.assignments().stream().collect(groupingBy(Yearbook.Assignment::groupId));

    var index =
        GetSearchIndexResponse.newBuilder()
            .setMe(Caller.me().value().toString())
            .setAdmin(Caller.isAdmin());
    for (var superGroup : this.superGroups.list()) {
      var result = superGroup(superGroup);
      for (var group : groups.getOrDefault(superGroup.id(), List.of())) {
        result.addGroups(group(group, members.getOrDefault(group.id(), List.of())));
      }
      index.addSuperGroups(result);
    }
    this.yearbook.profiles().forEach(person -> index.addPeople(person(person)));
    this.posts.list().forEach(post -> index.addPosts(post(post)));
    return index.build();
  }

  private static SearchSuperGroup.Builder superGroup(SuperGroupSummary superGroup) {
    return SearchSuperGroup.newBuilder()
        .setId(superGroup.id().toString())
        .setName(superGroup.prettyName())
        .setType(superGroup.type())
        .setTypeLabel(SuperGroupTypes.label(superGroup.type()))
        .setDescription(superGroup.enDescription());
  }

  private static SearchGroup.Builder group(
      GroupSummary group, List<Yearbook.Assignment> assignments) {
    var result =
        SearchGroup.newBuilder()
            .setId(group.id().toString())
            .setName(group.prettyName())
            .setBaseName(group.baseName())
            .setYears(nullToEmpty(group.years()))
            .setAvatarVersion(group.avatarVersion())
            .setBannerVersion(group.bannerVersion());
    if (group.yearStart() != null) result.setYearStart(group.yearStart());
    if (group.yearEnd() != null) result.setYearEnd(group.yearEnd());
    for (var assignment : assignments) {
      result.addMembers(
          SearchMember.newBuilder()
              .setUserId(assignment.userId().toString())
              .setPostId(assignment.postId().toString())
              .setUnofficialPostName(nullToEmpty(assignment.unofficialPostName())));
    }
    return result;
  }

  private static SearchPerson.Builder person(PublicProfile person) {
    return SearchPerson.newBuilder()
        .setId(person.id().toString())
        .setNick(person.nick())
        .setAvatarVersion(person.avatarVersion())
        .setFirstName(person.firstName())
        .setLastName(person.lastName())
        .setCid(person.cid());
  }

  private static SearchPost.Builder post(Post post) {
    var result =
        SearchPost.newBuilder()
            .setId(post.id().toString())
            .setEnName(post.enName())
            .setSvName(post.svName());
    if (Caller.isAdmin()) result.setEmailPrefix(nullToEmpty(post.emailPrefix()));
    return result;
  }

  private static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }
}
