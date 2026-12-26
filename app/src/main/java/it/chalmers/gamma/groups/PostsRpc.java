package it.chalmers.gamma.groups;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.platform.FieldErrors;
import it.chalmers.gamma.platform.Text;
import it.chalmers.gamma.platform.rpc.Allow;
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
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class PostsRpc implements PostServiceRpc {

  private final Posts posts;
  private final Yearbook yearbook;

  PostsRpc(Posts posts, Yearbook yearbook) {
    this.posts = posts;
    this.yearbook = yearbook;
  }

  @Override
  @Allow(Who.MEMBER)
  public ListPostsResponse listPosts(ListPostsRequest request) {
    return ListPostsResponse.newBuilder()
        .addAllPosts(
            this.posts.list().stream()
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
    var post = this.posts.get(Post.id(request.getId()));

    GetPostResponse.Builder response =
        GetPostResponse.newBuilder()
            .setId(post.id().toString())
            .setSvName(post.svName())
            .setEnName(post.enName())
            .setVersion(post.version());
    if (Caller.isAdmin()) {
      response.setEmailPrefix(nullToEmpty(post.emailPrefix()));
    }
    for (Yearbook.PostHolders row : this.yearbook.holders(post.id())) {
      response.addHolders(
          PostHolderGroup.newBuilder()
              .setSuperGroupId(row.newest().superGroup().id().toString())
              .setSuperGroupName(row.newest().superGroup().prettyName())
              .setAlumni(SuperGroupTypes.isAlumni(row.newest().superGroup().type()))
              .setLatestGroupId(row.newest().id().toString())
              .setLatestGroupAvatarVersion(nullToEmpty(row.newest().avatarVersion()))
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
    check(request.getSvName(), request.getEnName(), request.getEmailPrefix());
    var id = PostId.generate();
    this.posts.add(
        id, new Text(request.getSvName(), request.getEnName()), request.getEmailPrefix());
    return CreatePostResponse.newBuilder().setId(id.value().toString()).build();
  }

  @Override
  @Allow(Who.ADMIN)
  public UpdatePostResponse updatePost(UpdatePostRequest request) {
    var id = Post.id(request.getId());
    check(request.getSvName(), request.getEnName(), request.getEmailPrefix());
    this.posts.change(
        id,
        request.getVersion(),
        new Text(request.getSvName(), request.getEnName()),
        request.getEmailPrefix());
    return UpdatePostResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.ADMIN)
  public DeletePostResponse deletePost(DeletePostRequest request) {
    this.posts.delete(Post.id(request.getId()));
    return DeletePostResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.ADMIN)
  public SetPostOrderResponse setPostOrder(SetPostOrderRequest request) {
    var order = request.getIdsList().stream().map(Post::id).toList();
    var loaded = request.getLoadedIdsList().stream().map(Post::id).toList();
    this.posts.setOrder(order, loaded.isEmpty() ? Optional.empty() : Optional.of(loaded));
    return SetPostOrderResponse.getDefaultInstance();
  }

  private static void check(String svName, String enName, String emailPrefix) {
    new FieldErrors()
        .check("svName", Posts.NAME, svName)
        .check("enName", Posts.NAME, enName)
        .check("emailPrefix", Posts.EMAIL_PREFIX, emailPrefix)
        .throwIfAny();
  }

  private static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }
}
