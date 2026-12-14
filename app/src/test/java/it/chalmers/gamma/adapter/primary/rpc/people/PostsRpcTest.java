package it.chalmers.gamma.adapter.primary.rpc.people;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.directory.Yearbook;
import it.chalmers.gamma.app.post.PostFacade;
import it.chalmers.gamma.app.post.domain.EmailPrefix;
import it.chalmers.gamma.app.post.domain.Order;
import it.chalmers.gamma.app.post.domain.Post;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.post.domain.PostRepository;
import it.chalmers.gamma.app.user.domain.*;
import it.chalmers.gamma.rpc.v1.CreatePostRequest;
import it.chalmers.gamma.rpc.v1.DeletePostRequest;
import it.chalmers.gamma.rpc.v1.FieldViolation;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import it.chalmers.gamma.rpc.v1.GetPostRequest;
import it.chalmers.gamma.rpc.v1.SetPostOrderRequest;
import it.chalmers.gamma.rpc.v1.UpdatePostRequest;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class PostsRpcTest {

  private static final UUID POST_ID = UUID.randomUUID();

  @AfterEach
  void signOut() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void onlyAdminsSeeTheEmailPrefix() {
    signIn(false);
    assertEquals("", rpc().getPost(get()).getEmailPrefix());
    signIn(true);
    assertEquals("styrit", rpc().getPost(get()).getEmailPrefix());
  }

  @Test
  void nonAdminsCannotChangePosts() {
    signIn(false);
    PostsRpc rpc = rpc();
    assertThrows(
        AccessGuard.AccessDeniedException.class,
        () ->
            rpc.createPost(
                CreatePostRequest.newBuilder()
                    .setSvName("Ordförande")
                    .setEnName("Chairman")
                    .build()));
    assertThrows(
        AccessGuard.AccessDeniedException.class,
        () ->
            rpc.updatePost(
                UpdatePostRequest.newBuilder()
                    .setId(POST_ID.toString())
                    .setSvName("Ordförande")
                    .setEnName("Chairman")
                    .build()));
    assertThrows(
        AccessGuard.AccessDeniedException.class,
        () -> rpc.deletePost(DeletePostRequest.newBuilder().setId(POST_ID.toString()).build()));
    assertThrows(
        AccessGuard.AccessDeniedException.class,
        () ->
            rpc.setPostOrder(SetPostOrderRequest.newBuilder().addIds(POST_ID.toString()).build()));
  }

  @Test
  void invalidNamesAreFieldErrorsAndNothingIsSaved() {
    signIn(true);
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                rpc()
                    .createPost(
                        CreatePostRequest.newBuilder()
                            .setSvName("")
                            .setEnName("<script>")
                            .build()));
    assertEquals(RpcCode.INVALID_ARGUMENT, error.code());
    List<String> fields =
        ((FieldViolations) error.details().getFirst())
            .getViolationsList().stream().map(FieldViolation::getField).toList();
    assertEquals(List.of("svName", "enName"), fields);
  }

  @Test
  void anEmailPrefixLongerThanCanBeStoredIsAFieldError() {
    signIn(true);
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                rpc()
                    .createPost(
                        CreatePostRequest.newBuilder()
                            .setSvName("Ordförande")
                            .setEnName("Chairman")
                            .setEmailPrefix("a".repeat(21))
                            .build()));
    FieldViolation violation =
        ((FieldViolations) error.details().getFirst()).getViolationsList().getFirst();
    assertEquals("emailPrefix", violation.getField());
    assertEquals("Must be at most 20 characters", violation.getMessage());
  }

  @Test
  void unknownPostsAreNotFound() {
    signIn(true);
    RpcException error =
        assertThrows(
            RpcException.class,
            () -> rpc().getPost(GetPostRequest.newBuilder().setId("not-a-uuid").build()));
    assertEquals(RpcCode.NOT_FOUND, error.code());
  }

  @Test
  void aPostDeletedWhileItsFormWasOpenIsNotFound() {
    signIn(true);
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                rpc()
                    .updatePost(
                        UpdatePostRequest.newBuilder()
                            .setId(POST_ID.toString())
                            .setVersion(1)
                            .setSvName("Ordförande")
                            .setEnName("Chairman")
                            .build()));
    assertEquals(RpcCode.NOT_FOUND, error.code());
  }

  private static GetPostRequest get() {
    return GetPostRequest.newBuilder().setId(POST_ID.toString()).build();
  }

  private static PostsRpc rpc() {
    PostRepository posts =
        (PostRepository)
            Proxy.newProxyInstance(
                PostRepository.class.getClassLoader(),
                new Class<?>[] {PostRepository.class},
                (proxy, method, args) -> {
                  if (method.getName().equals("save")) {
                    throw new PostRepository.PostNotFoundException();
                  }
                  if (!method.getName().equals("get")) {
                    throw new AssertionError("Unexpected call: " + method.getName());
                  }
                  return Optional.of(
                      new Post(
                          new PostId(POST_ID),
                          0,
                          new Text("Ordförande", "Chairman"),
                          new EmailPrefix("styrit"),
                          new Order(0)));
                });
    PostFacade postFacade =
        new PostFacade(new AccessGuard(new AuthenticationExtractor(), null), posts);
    return new PostsRpc(
        postFacade,
        new Yearbook(null, null) {
          @Override
          public List<HolderRow> holders(UUID id) {
            assertEquals(POST_ID, id);
            return List.of();
          }
        });
  }

  private static void signIn(boolean admin) {
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                new UserAuthentication(new UserId(UUID.randomUUID()), admin), null, List.of()));
  }
}
