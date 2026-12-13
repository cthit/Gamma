package it.chalmers.gamma.adapter.primary.rpc;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.ByteString;
import it.chalmers.gamma.app.admin.UsableAdminGuard;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.user.domain.UserRepository;
import it.chalmers.gamma.rpc.v1.GetSessionRequest;
import it.chalmers.gamma.rpc.v1.GetSessionResponse;
import it.chalmers.gamma.rpc.v1.MyPostName;
import it.chalmers.gamma.rpc.v1.SetAvatarRequest;
import it.chalmers.gamma.rpc.v1.SetAvatarResponse;
import it.chalmers.gamma.rpc.v1.UpdateMyPostNamesRequest;
import it.chalmers.gamma.rpc.v1.UpdateMyPostNamesResponse;
import jakarta.servlet.ServletException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.util.unit.DataSize;

class RpcDispatcherTest {

  private static final String SERVICE = "gamma.web.v1.SessionService";
  private static final String CALL = RpcDispatcher.PATH + SERVICE + "/GetSession";
  private static final String UPLOAD = RpcDispatcher.PATH + SERVICE + "/SetAvatar";
  private static final String NAMES = RpcDispatcher.PATH + SERVICE + "/UpdateMyPostNames";

  private final List<Object> invoked = new ArrayList<>();

  private RuntimeException failure;

  private final List<String> snapshots = new ArrayList<>();

  private final PlatformTransactionManager transactions =
      new PlatformTransactionManager() {
        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
          snapshots.add(
              "began read-only="
                  + definition.isReadOnly()
                  + " isolation="
                  + definition.getIsolationLevel());
          return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {
          snapshots.add(status.isRollbackOnly() ? "ended without a commit" : "committed");
        }

        @Override
        public void rollback(TransactionStatus status) {
          snapshots.add("rolled back");
        }
      };

  private final RpcDispatcher dispatcher =
      new RpcDispatcher(
          List.of(() ->
              new RpcServiceDefinition(
                  SERVICE,
                  List.of(
                      RpcMethod.query(
                          "GetSession",
                          GetSessionRequest.getDefaultInstance(),
                          request -> {
                            RpcContext.response().setHeader("Referrer-Policy", "no-referrer");
                            if (this.failure != null) {
                              throw this.failure;
                            }
                            return GetSessionResponse.newBuilder().setCsrfToken("t").build();
                          }),
                      RpcMethod.command(
                          "SetAvatar",
                          SetAvatarRequest.getDefaultInstance(),
                          request -> SetAvatarResponse.getDefaultInstance()),
                      RpcMethod.command(
                          "UpdateMyPostNames",
                          UpdateMyPostNamesRequest.getDefaultInstance(),
                          request -> {
                            this.invoked.add(request);
                            return UpdateMyPostNamesResponse.getDefaultInstance();
                          })))),
          this.transactions,
          DataSize.ofMegabytes(3));

  private final MockMvc mvc =
      MockMvcBuilders.standaloneSetup(this.dispatcher)
          .setControllerAdvice(new RpcExceptionAdvice())
          .build();

  @Test
  void answersInTheRequestFormatRegardlessOfAccept() throws Exception {
    MockHttpServletRequest request = request(CALL, "Application/Proto", new byte[0]);
    request.addHeader("Accept", "application/json");
    request.addHeader("Content-Encoding", "IDENTITY");
    MockHttpServletResponse proto = call(request);
    assertEquals(200, proto.getStatus());
    assertEquals("application/proto", proto.getContentType());
    assertEquals("no-store", proto.getHeader("Cache-Control"));
    assertEquals("no-referrer", proto.getHeader("Referrer-Policy"));
    assertArrayEquals(
        GetSessionResponse.newBuilder().setCsrfToken("t").build().toByteArray(),
        proto.getContentAsByteArray());
    assertEquals(proto.getContentAsByteArray().length, proto.getContentLength());

    request =
        request(CALL, "application/json; charset=utf-8", "{}".getBytes(StandardCharsets.UTF_8));
    request.addHeader("Accept", "application/proto");
    MockHttpServletResponse json = call(request);
    assertEquals(200, json.getStatus());
    assertEquals("application/json", json.getContentType());
    assertEquals("no-store", json.getHeader("Cache-Control"));
    assertEquals("{\"csrfToken\":\"t\"}", json.getContentAsString());
    assertEquals(json.getContentAsByteArray().length, json.getContentLength());
  }

  @Test
  void aQueryIsAnsweredFromOneReadOnlySnapshotAndACommandChoosesItsOwnTransactions()
      throws Exception {
    assertEquals(200, call(request(CALL, "application/proto", new byte[0])).getStatus());
    assertEquals(
        List.of(
            "began read-only=true isolation=" + TransactionDefinition.ISOLATION_REPEATABLE_READ,
            "ended without a commit"),
        this.snapshots);

    this.snapshots.clear();
    this.failure = new AccessGuard.AccessDeniedException();
    assertEquals(403, call(request(CALL, "application/proto", new byte[0])).getStatus());
    assertEquals("rolled back", this.snapshots.getLast());

    this.snapshots.clear();
    assertEquals(200, call(request(UPLOAD, "application/proto", new byte[0])).getStatus());
    assertEquals(List.of(), this.snapshots);
  }

  @Test
  void rejectsUnsupportedTransportBeforeLookingUpTheMethod() throws Exception {
    String unknown = CALL + "Unknown";
    assertError(call(request(unknown, null, new byte[0])), 415, "unknown");
    assertError(call(request(unknown, "application/grpc+proto", new byte[0])), 415, "unknown");
    MockHttpServletRequest compressed = request(unknown, "application/proto", new byte[0]);
    compressed.addHeader("Content-Encoding", "gzip");
    assertError(call(compressed), 501, "unimplemented");
    assertError(call(unknown, new byte[0]), 404, "unimplemented");
  }

  @Test
  void rejectsMalformedMessagesAndUnknownJsonFieldsBeforeInvocation() throws Exception {
    assertError(call(NAMES, new byte[] {0}), 400, "invalid_argument");
    for (String json : List.of("{", "{\"unknown\":1}")) {
      assertError(
          call(request(NAMES, "application/json", json.getBytes(StandardCharsets.UTF_8))),
          400,
          "invalid_argument");
    }
    assertTrue(this.invoked.isEmpty());
  }

  @Test
  void binaryCallsGetJsonErrorsWithUnpaddedProtobufDetails() throws Exception {
    this.failure = RpcException.redirect("/login");
    MockHttpServletResponse response = call(CALL, new byte[0]);
    assertError(response, 401, "unauthenticated");
    assertEquals("no-referrer", response.getHeader("Referrer-Policy"));
    assertEquals(
        "{\"code\":\"unauthenticated\",\"message\":\"Continue on another page\","
            + "\"details\":[{\"type\":\"gamma.web.v1.Redirect\",\"value\":\"CgYvbG9naW4\"}]}",
        response.getContentAsString());
  }

  @Test
  void translatesDomainFailuresAndHidesUnexpectedFailures() throws Exception {
    this.failure = new AccessGuard.AccessDeniedException();
    assertError(call(CALL, new byte[0]), 403, "permission_denied");
    this.failure = new StaleDomainObjectException();
    assertError(call(CALL, new byte[0]), 409, "aborted");
    this.failure = new UsableAdminGuard.NoUsableAdminLeftException();
    assertError(call(CALL, new byte[0]), 400, "failed_precondition");
    this.failure = new UserRepository.UserNotFoundException();
    assertError(call(CALL, new byte[0]), 404, "not_found");
    this.failure = new IllegalStateException("private error");
    MockHttpServletResponse response = call(CALL, new byte[0]);
    assertError(response, 500, "internal");
    assertEquals(
        "{\"code\":\"internal\",\"message\":\"Something went wrong. Try again.\"}",
        response.getContentAsString());
  }

  @Test
  void leavesSecurityFailuresToTheFilterChain() {
    for (RuntimeException error :
        List.of(new AccessDeniedException("denied"), new BadCredentialsException("bad"))) {
      this.failure = error;
      ServletException failure =
          assertThrows(ServletException.class, () -> call(CALL, new byte[0]));
      assertSame(error, failure.getCause());
    }
  }

  @Test
  void neverServesACallWhoseUrlIsEncoded() throws Exception {
    for (String uri :
        List.of(
            "/%72pc/" + SERVICE + "/GetSession",
            "/rp%63/" + SERVICE + "/GetSession",
            "/rpc;x=y/" + SERVICE + "/GetSession")) {
      MockHttpServletRequest request = request(CALL, "application/proto", new byte[0]);
      request.setRequestURI(uri);
      assertError(call(request), 404, "unimplemented");
    }
  }

  @Test
  void aCallMaySendNoMoreThanAForm() throws Exception {
    int limit = (int) RpcDispatcher.MAX_REQUEST_BYTES;

    byte[] atLimit = unknownField(limit - 4);
    assertEquals(limit, atLimit.length);
    assertEquals(200, call(CALL, atLimit).getStatus());
    assertError(call(CALL, new byte[limit + 1]), 413, "resource_exhausted");
  }

  @Test
  void enforcesTheLimitWithoutAContentLength() throws Exception {
    MockHttpServletRequest request =
        new MockHttpServletRequest("POST", CALL) {
          @Override
          public long getContentLengthLong() {
            return -1;
          }
        };
    request.setServletPath(CALL);
    request.setContentType("application/proto");
    request.setContent(new byte[(int) RpcDispatcher.MAX_REQUEST_BYTES + 1]);
    assertError(call(request), 413, "resource_exhausted");
  }

  @Test
  void onlyACallThatSendsAFileMaySendAsMuchAsAnUpload() throws Exception {
    byte[] image = new byte[(int) DataSize.ofMegabytes(2).toBytes()];
    byte[] request =
        SetAvatarRequest.newBuilder().setImage(ByteString.copyFrom(image)).build().toByteArray();
    assertEquals(200, call(UPLOAD, request).getStatus());

    byte[] tooLarge = new byte[(int) DataSize.ofMegabytes(3).toBytes() + 1];
    assertError(call(UPLOAD, tooLarge), 413, "resource_exhausted");
  }

  @Test
  void textThatCantBeStoredIsInvalid() throws Exception {
    for (String text : List.of("a\0b", "\0", "a\uD800b", "\uDC00", "a\uD800")) {
      byte[] proto =
          UpdateMyPostNamesRequest.newBuilder()
              .setGroupId("g")
              .addPosts(MyPostName.newBuilder().setPostId("p").setLoadedUnofficialPostName(text))
              .build()
              .toByteArray();
      String json =
          "{\"posts\":[{\"postId\":\"p\",\"unofficialPostName\":\""
              + text.chars().mapToObj(c -> String.format("\\u%04x", c)).reduce("", String::concat)
              + "\"}]}";
      List<MockHttpServletResponse> responses = new ArrayList<>();
      responses.add(
          call(request(NAMES, "application/json", json.getBytes(StandardCharsets.UTF_8))));
      if (text.indexOf('\0') >= 0) {
        responses.add(call(NAMES, proto));
      }
      for (MockHttpServletResponse response : responses) {
        assertError(response, 400, "invalid_argument");
      }
    }
    assertEquals(List.of(), this.invoked);

    byte[] fine =
        UpdateMyPostNamesRequest.newBuilder()
            .addPosts(
                MyPostName.newBuilder()
                    .setPostId("p")
                    .setUnofficialPostName("Big boss \uD83D\uDC1F"))
            .build()
            .toByteArray();
    assertEquals(200, call(NAMES, fine).getStatus());
    assertEquals(1, this.invoked.size());
  }

  private static byte[] unknownField(int size) {
    return SetAvatarRequest.newBuilder()
        .setImage(ByteString.copyFrom(new byte[size]))
        .build()
        .toByteArray();
  }

  private static void assertError(MockHttpServletResponse response, int status, String code)
      throws Exception {
    assertEquals(status, response.getStatus());
    assertEquals("application/json;charset=UTF-8", response.getContentType());
    assertEquals("no-store", response.getHeader("Cache-Control"));
    assertTrue(response.getContentAsString().contains("\"code\":\"" + code + "\""));
  }

  private MockHttpServletResponse call(String path, byte[] body) throws Exception {
    return call(request(path, "application/proto", body));
  }

  private static MockHttpServletRequest request(String path, String contentType, byte[] body) {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
    request.setServletPath(path);
    request.setContentType(contentType);
    request.setContent(body);
    return request;
  }

  private MockHttpServletResponse call(MockHttpServletRequest request) throws Exception {
    return this.mvc.perform(context -> request).andReturn().getResponse();
  }
}
