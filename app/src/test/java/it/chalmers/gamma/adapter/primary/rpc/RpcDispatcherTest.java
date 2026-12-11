package it.chalmers.gamma.adapter.primary.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.protobuf.ByteString;
import it.chalmers.gamma.rpc.v1.GetSessionRequest;
import it.chalmers.gamma.rpc.v1.GetSessionResponse;
import it.chalmers.gamma.rpc.v1.MyPostName;
import it.chalmers.gamma.rpc.v1.SetAvatarRequest;
import it.chalmers.gamma.rpc.v1.SetAvatarResponse;
import it.chalmers.gamma.rpc.v1.UpdateMyPostNamesRequest;
import it.chalmers.gamma.rpc.v1.UpdateMyPostNamesResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.util.unit.DataSize;

class RpcDispatcherTest {

  private static final String SERVICE = "gamma.web.v1.SessionService";
  private static final String CALL = RpcDispatcher.PATH + SERVICE + "/GetSession";
  private static final String UPLOAD = RpcDispatcher.PATH + SERVICE + "/SetAvatar";
  private static final String NAMES = RpcDispatcher.PATH + SERVICE + "/UpdateMyPostNames";

  /** The requests that reached a method. */
  private final List<Object> invoked = new ArrayList<>();

  private final RpcDispatcher dispatcher =
      new RpcDispatcher(
          List.of(() ->
              new RpcServiceDefinition(
                  SERVICE,
                  List.of(
                      RpcMethod.of(
                          "GetSession",
                          GetSessionRequest.getDefaultInstance(),
                          request -> GetSessionResponse.newBuilder().setCsrfToken("t").build()),
                      RpcMethod.of(
                          "SetAvatar",
                          SetAvatarRequest.getDefaultInstance(),
                          request -> SetAvatarResponse.getDefaultInstance()),
                      RpcMethod.of(
                          "UpdateMyPostNames",
                          UpdateMyPostNamesRequest.getDefaultInstance(),
                          request -> {
                            this.invoked.add(request);
                            return UpdateMyPostNamesResponse.getDefaultInstance();
                          })))),
          DataSize.ofMegabytes(3));

  @Test
  void answersACall() throws Exception {
    assertEquals(200, call(CALL, CALL).getStatus());
  }

  /** {@link RpcOriginFilter} turns these away before, but the dispatcher never serves them. */
  @Test
  void neverServesACallWhoseUrlIsEncoded() throws Exception {
    for (String uri :
        List.of(
            "/%72pc/" + SERVICE + "/GetSession",
            "/rp%63/" + SERVICE + "/GetSession",
            "/rpc;x=y/" + SERVICE + "/GetSession")) {
      assertEquals(404, call(uri, CALL).getStatus(), uri);
    }
  }

  /** Anyone can call some methods, so what a call may send is kept small. */
  @Test
  void aCallMaySendNoMoreThanAForm() throws Exception {
    byte[] small = new byte[(int) RpcDispatcher.MAX_REQUEST_BYTES];
    byte[] large = new byte[(int) RpcDispatcher.MAX_REQUEST_BYTES + 1];

    // Unknown fields of the request, which are read and ignored.
    assertEquals(200, call(CALL, CALL, "GetSession", unknownField(small.length - 8)).getStatus());
    assertEquals(413, call(CALL, CALL, "GetSession", large).getStatus());
  }

  @Test
  void onlyACallThatSendsAFileMaySendAsMuchAsAnUpload() throws Exception {
    byte[] image = new byte[(int) DataSize.ofMegabytes(2).toBytes()];
    byte[] request =
        SetAvatarRequest.newBuilder().setImage(ByteString.copyFrom(image)).build().toByteArray();
    assertEquals(200, call(UPLOAD, UPLOAD, "SetAvatar", request).getStatus());

    byte[] tooLarge = new byte[(int) DataSize.ofMegabytes(3).toBytes() + 1];
    assertEquals(413, call(UPLOAD, UPLOAD, "SetAvatar", tooLarge).getStatus());
  }

  /**
   * PostgreSQL can't store or compare a NUL character or a lone surrogate, so a query with one
   * fails. No method gets a request with one, wherever in it: such as in the name a change was made
   * from, which is only compared.
   */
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
          call(
              NAMES,
              NAMES,
              "UpdateMyPostNames",
              "application/json",
              json.getBytes(StandardCharsets.UTF_8)));
      // Binary protobuf sends text as UTF-8, which has no lone surrogates.
      if (text.indexOf('\0') >= 0) {
        responses.add(call(NAMES, NAMES, "UpdateMyPostNames", proto));
      }
      for (MockHttpServletResponse response : responses) {
        assertEquals(400, response.getStatus(), text);
        assertEquals(true, response.getContentAsString().contains("\"invalid_argument\""), text);
      }
    }
    assertEquals(List.of(), this.invoked);

    // Any other text, a pair of surrogates too, reaches the method.
    byte[] fine =
        UpdateMyPostNamesRequest.newBuilder()
            .addPosts(
                MyPostName.newBuilder()
                    .setPostId("p")
                    .setUnofficialPostName("Big boss \uD83D\uDC1F"))
            .build()
            .toByteArray();
    assertEquals(200, call(NAMES, NAMES, "UpdateMyPostNames", fine).getStatus());
    assertEquals(1, this.invoked.size());
  }

  /** A request of {@code size} bytes or a little more, all of an unknown bytes field. */
  private static byte[] unknownField(int size) {
    return SetAvatarRequest.newBuilder()
        .setImage(ByteString.copyFrom(new byte[size]))
        .build()
        .toByteArray();
  }

  private MockHttpServletResponse call(String uri, String path) throws Exception {
    return call(uri, path, "GetSession", new byte[0]);
  }

  private MockHttpServletResponse call(String uri, String path, String method, byte[] body)
      throws Exception {
    return call(uri, path, method, "application/proto", body);
  }

  private MockHttpServletResponse call(
      String uri, String path, String method, String contentType, byte[] body) throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", uri);
    request.setRequestURI(uri);
    request.setServletPath(path);
    request.setContentType(contentType);
    request.setContent(body);
    MockHttpServletResponse response = new MockHttpServletResponse();
    this.dispatcher.handle(SERVICE, method, request, response);
    return response;
  }
}
