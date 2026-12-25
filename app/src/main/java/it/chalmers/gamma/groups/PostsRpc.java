package it.chalmers.gamma.groups;

import static it.chalmers.gamma.platform.ValidationHelper.IS_NOT_EMPTY;
import static it.chalmers.gamma.platform.ValidationHelper.MAX_LENGTH;
import static it.chalmers.gamma.platform.ValidationHelper.SANITIZED_HTML;
import static it.chalmers.gamma.platform.ValidationHelper.withValidators;

import it.chalmers.gamma.access.AuthenticationExtractor;
import it.chalmers.gamma.access.UserAuthentication;
import it.chalmers.gamma.groups.EmailPrefix.EmailPrefixValidator;
import it.chalmers.gamma.platform.UUIDValidator;
import it.chalmers.gamma.platform.Validator;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.FieldErrors;
import it.chalmers.gamma.platform.rpc.RpcCode;
import it.chalmers.gamma.platform.rpc.RpcException;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.CreatePostRequest;
import it.chalmers.gamma.rpc.v1.CreatePostResponse;
import it.chalmers.gamma.rpc.v1.DeletePostRequest;
import it.chalmers.gamma.rpc.v1.DeletePostResponse;
import it.chalmers.gamma.rpc.v1.GetPostRequest;
import it.chalmers.gamma.rpc.v1.GetPostResponse;
import it.chalmers.gamma.rpc.v1.ListPostsRequest;
import it.chalmers.gamma.rpc.v1.ListPostsResponse;
import it.chalmers.gamma.rpc.v1.ListedPost;
import it.chalmers.gamma.rpc.v1.PostHolder;
import it.chalmers.gamma.rpc.v1.PostHolderGroup;
import it.chalmers.gamma.rpc.v1.PostServiceRpc;
import it.chalmers.gamma.rpc.v1.SetPostOrderRequest;
import it.chalmers.gamma.rpc.v1.SetPostOrderResponse;
import it.chalmers.gamma.rpc.v1.UpdatePostRequest;
import it.chalmers.gamma.rpc.v1.UpdatePostResponse;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class PostsRpc implements PostServiceRpc {

  static final Validator<String> NAME =
      withValidators(IS_NOT_EMPTY, SANITIZED_HTML, MAX_LENGTH.apply(2048));

  private final PostFacade postFacade;
  private final Yearbook yearbook;

  public PostsRpc(PostFacade postFacade, Yearbook yearbook) {
    this.postFacade = postFacade;
    this.yearbook = yearbook;
  }

  @Override
  @Allow(Who.MEMBER)
  public ListPostsResponse listPosts(ListPostsRequest request) {
    return ListPostsResponse.newBuilder()
        .addAllPosts(
            this.postFacade.getAll().stream()
                .sorted(Comparator.comparingInt(PostSummary::order))
                .map(post ->
                    ListedPost.newBuilder()
                        .setId(post.id().toString())
                        .setSvName(post.svName())
                        .setEnName(post.enName())
                        .setOrder(post.order())
                        .build())
                .toList())
        .build();
  }

  @Override
  @Allow(Who.MEMBER)
  public GetPostResponse getPost(GetPostRequest request) {
    UUID id = postId(request.getId());
    PostSummary post = this.postFacade.get(id).orElseThrow(PostsRpc::postNotFound);

    GetPostResponse.Builder response =
        GetPostResponse.newBuilder()
            .setId(post.id().toString())
            .setSvName(post.svName())
            .setEnName(post.enName())
            .setVersion(post.version());
    if (isAdmin()) {
      response.setEmailPrefix(nullToEmpty(post.emailPrefix()));
    }
    for (Yearbook.HolderRow row : this.yearbook.holders(id)) {
      response.addHolders(
          PostHolderGroup.newBuilder()
              .setSuperGroupId(row.superGroup().id().toString())
              .setSuperGroupName(row.superGroup().prettyName())
              .setAlumni(SuperGroupTypes.isAlumni(row.superGroup().type()))
              .setLatestGroupId(row.latest().id().toString())
              .setLatestGroupAvatarVersion(nullToEmpty(row.latest().avatarVersion()))
              .addAllHolders(
                  row.holders().stream()
                      .map(holder ->
                          PostHolder.newBuilder()
                              .setUserId(holder.user().id().toString())
                              .setNick(holder.user().nick())
                              .setAvatarVersion(holder.user().avatarVersion())
                              .setGroupId(holder.group().id().toString())
                              .setGroupLabel(nullToEmpty(holder.group().yearsOrName()))
                              .build())
                      .toList()));
    }
    return response.build();
  }

  @Override
  @Allow(Who.ADMIN)
  public CreatePostResponse createPost(CreatePostRequest request) {
    validate(request.getSvName(), request.getEnName(), request.getEmailPrefix());
    UUID id =
        this.postFacade.create(
            new PostFacade.NewPost(
                request.getSvName(), request.getEnName(), request.getEmailPrefix()));
    return CreatePostResponse.newBuilder().setId(id.toString()).build();
  }

  @Override
  @Allow(Who.ADMIN)
  public UpdatePostResponse updatePost(UpdatePostRequest request) {
    UUID id = postId(request.getId());
    validate(request.getSvName(), request.getEnName(), request.getEmailPrefix());
    try {
      this.postFacade.update(
          new PostFacade.UpdatePost(
              id,
              request.getVersion(),
              request.getSvName(),
              request.getEnName(),
              request.getEmailPrefix()));
    } catch (PostRepository.PostNotFoundException e) {
      throw postNotFound();
    }
    return UpdatePostResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.ADMIN)
  public DeletePostResponse deletePost(DeletePostRequest request) {
    try {
      this.postFacade.delete(postId(request.getId()));
    } catch (PostRepository.PostNotFoundException e) {
      throw postNotFound();
    } catch (PostRepository.PostIsUsedException e) {
      throw RpcException.failedPrecondition(
          "Members of groups still have this post. Remove them from it first.");
    }
    return DeletePostResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.ADMIN)
  public SetPostOrderResponse setPostOrder(SetPostOrderRequest request) {
    List<UUID> ids = request.getIdsList().stream().map(PostsRpc::postId).toList();
    List<UUID> loaded = request.getLoadedIdsList().stream().map(PostsRpc::postId).toList();
    try {
      this.postFacade.setOrder(ids, loaded.isEmpty() ? Optional.empty() : Optional.of(loaded));
    } catch (PostRepository.PostsChangedException e) {
      throw new RpcException(
          RpcCode.FAILED_PRECONDITION, "The posts have changed. Reload the page and try again.");
    }
    return SetPostOrderResponse.getDefaultInstance();
  }

  private static void validate(String svName, String enName, String emailPrefix) {
    new FieldErrors()
        .check("svName", NAME, svName)
        .check("enName", NAME, enName)
        .check("emailPrefix", new EmailPrefixValidator(), emailPrefix)
        .throwIfAny();
  }

  private static UUID postId(String id) {
    if (!UUIDValidator.isValidUUID(id)) {
      throw postNotFound();
    }
    return UUID.fromString(id);
  }

  private static RpcException postNotFound() {
    return RpcException.notFound("The post was not found.");
  }

  private static boolean isAdmin() {
    return AuthenticationExtractor.getAuthentication() instanceof UserAuthentication signedIn
        && signedIn.isAdmin();
  }

  private static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }
}
