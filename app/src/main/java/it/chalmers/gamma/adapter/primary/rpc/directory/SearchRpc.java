package it.chalmers.gamma.adapter.primary.rpc.directory;

import it.chalmers.gamma.app.group.GroupFacade;
import it.chalmers.gamma.app.post.PostFacade;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade;
import it.chalmers.gamma.app.user.UserFacade;
import it.chalmers.gamma.rpc.v1.GetSearchIndexRequest;
import it.chalmers.gamma.rpc.v1.GetSearchIndexResponse;
import it.chalmers.gamma.rpc.v1.SearchGroup;
import it.chalmers.gamma.rpc.v1.SearchMember;
import it.chalmers.gamma.rpc.v1.SearchPerson;
import it.chalmers.gamma.rpc.v1.SearchPost;
import it.chalmers.gamma.rpc.v1.SearchServiceRpc;
import it.chalmers.gamma.rpc.v1.SearchSuperGroup;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class SearchRpc implements SearchServiceRpc {

  private final UserFacade userFacade;
  private final GroupFacade groupFacade;
  private final SuperGroupFacade superGroupFacade;
  private final PostFacade postFacade;

  public SearchRpc(
      UserFacade userFacade,
      GroupFacade groupFacade,
      SuperGroupFacade superGroupFacade,
      PostFacade postFacade) {
    this.userFacade = userFacade;
    this.groupFacade = groupFacade;
    this.superGroupFacade = superGroupFacade;
    this.postFacade = postFacade;
  }

  @Override
  public GetSearchIndexResponse getSearchIndex(GetSearchIndexRequest request) {
    GetSearchIndexResponse.Builder index = GetSearchIndexResponse.newBuilder();
    boolean admin = false;
    if (AuthenticationExtractor.getAuthentication() instanceof UserAuthentication user) {
      admin = user.isAdmin();
      index.setMe(user.gammaUser().id().value().toString()).setAdmin(admin);
    }

    Map<UUID, List<GroupFacade.GroupWithMembersDTO>> groupsBySuperGroup =
        this.groupFacade.getAllWithMembers().stream()
            .collect(Collectors.groupingBy(group -> group.superGroup().id()));

    for (SuperGroupFacade.SuperGroupDTO superGroup : this.superGroupFacade.getAll()) {
      index.addSuperGroups(
          SearchSuperGroup.newBuilder()
              .setId(superGroup.id().toString())
              .setName(superGroup.prettyName())
              .setType(superGroup.type())
              .setTypeLabel(SuperGroupTypes.label(superGroup.type()))
              .setDescription(nullToEmpty(superGroup.enDescription()))
              .addAllGroups(
                  groupsBySuperGroup.getOrDefault(superGroup.id(), List.of()).stream()
                      .sorted(SuperGroupTypes.NEWEST_LAST.reversed())
                      .map(SearchRpc::group)
                      .toList()));
    }

    for (UserFacade.UserDTO user : this.userFacade.getAll()) {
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
    boolean showEmailPrefix = admin;
    this.postFacade.getAll().stream()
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

  private static SearchGroup group(GroupFacade.GroupWithMembersDTO group) {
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
    group
        .groupMembers()
        .forEach(member ->
            builder.addMembers(
                SearchMember.newBuilder()
                    .setUserId(member.user().id().toString())
                    .setPostId(member.post().id().toString())
                    .setUnofficialPostName(nullToEmpty(member.unofficialPostName()))));
    return builder.build();
  }

  private static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }
}
