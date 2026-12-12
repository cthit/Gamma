package it.chalmers.gamma.adapter.primary.rpc.directory;

import it.chalmers.gamma.app.directory.DirectoryQueries;
import it.chalmers.gamma.app.directory.DirectorySearch;
import it.chalmers.gamma.app.post.PostFacade;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.rpc.v1.GetSearchIndexRequest;
import it.chalmers.gamma.rpc.v1.GetSearchIndexResponse;
import it.chalmers.gamma.rpc.v1.SearchGroup;
import it.chalmers.gamma.rpc.v1.SearchMember;
import it.chalmers.gamma.rpc.v1.SearchPerson;
import it.chalmers.gamma.rpc.v1.SearchPost;
import it.chalmers.gamma.rpc.v1.SearchServiceRpc;
import it.chalmers.gamma.rpc.v1.SearchSuperGroup;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class SearchRpc implements SearchServiceRpc {

  private final DirectorySearch search;

  public SearchRpc(DirectorySearch search) {
    this.search = search;
  }

  @Override
  public GetSearchIndexResponse getSearchIndex(GetSearchIndexRequest request) {
    var result = search.load();
    var data = result.index();
    var index =
        GetSearchIndexResponse.newBuilder().setMe(result.me().toString()).setAdmin(result.admin());
    var groupsBySuperGroup =
        data.groups().stream().collect(Collectors.groupingBy(row -> row.group().superGroup().id()));
    for (var superGroup : data.superGroups()) {
      index.addSuperGroups(
          SearchSuperGroup.newBuilder()
              .setId(superGroup.id().toString())
              .setName(superGroup.prettyName())
              .setType(superGroup.type())
              .setTypeLabel(SuperGroupTypes.label(superGroup.type()))
              .setDescription(nullToEmpty(superGroup.enDescription()))
              .addAllGroups(
                  groupsBySuperGroup.getOrDefault(superGroup.id(), List.of()).stream()
                      .map(SearchRpc::group)
                      .toList()));
    }

    for (PublicProfile user : data.people()) {
      index.addPeople(
          SearchPerson.newBuilder()
              .setId(user.id().toString())
              .setNick(user.nick())
              .setAvatarVersion(user.avatarVersion())
              .setFirstName(user.firstName())
              .setLastName(user.lastName())
              .setCid(user.cid()));
    }

    // Only admins see the email prefix of a post, as on the post's page.
    boolean showEmailPrefix = result.admin();
    data.posts().stream()
        .sorted(Comparator.comparingInt(PostFacade.PostDTO::order))
        .forEach(post -> {
          SearchPost.Builder searchPost =
              SearchPost.newBuilder()
                  .setId(post.id().toString())
                  .setEnName(post.enName())
                  .setSvName(post.svName());
          if (showEmailPrefix) {
            searchPost.setEmailPrefix(nullToEmpty(post.emailPrefix()));
          }
          index.addPosts(searchPost);
        });

    return index.build();
  }

  private static SearchGroup group(DirectoryQueries.SearchGroup row) {
    var group = row.group();
    SearchGroup.Builder builder =
        SearchGroup.newBuilder()
            .setId(group.id().toString())
            .setName(group.prettyName())
            .setBaseName(group.baseName())
            .setYears(nullToEmpty(group.years()))
            .setAvatarVersion(nullToEmpty(group.avatarVersion()))
            .setBannerVersion(nullToEmpty(group.bannerVersion()));
    if (group.yearStart() != null) {
      builder.setYearStart(group.yearStart());
    }
    if (group.yearEnd() != null) {
      builder.setYearEnd(group.yearEnd());
    }
    row.members()
        .forEach(member ->
            builder.addMembers(
                SearchMember.newBuilder()
                    .setUserId(member.userId().toString())
                    .setPostId(member.postId().toString())
                    .setUnofficialPostName(nullToEmpty(member.unofficialPostName()))));
    return builder.build();
  }

  private static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }
}
