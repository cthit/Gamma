package it.chalmers.gamma.web;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.ByteString;
import it.chalmers.gamma.rpc.v1.CreatePostRequest;
import it.chalmers.gamma.rpc.v1.GetMeRequest;
import it.chalmers.gamma.rpc.v1.ListPostsRequest;
import it.chalmers.gamma.rpc.v1.MeServiceRpc;
import it.chalmers.gamma.rpc.v1.MyPostName;
import it.chalmers.gamma.rpc.v1.PostServiceRpc;
import it.chalmers.gamma.rpc.v1.SetAvatarRequest;
import it.chalmers.gamma.rpc.v1.UpdateMeRequest;
import it.chalmers.gamma.rpc.v1.UpdateMyPostNamesRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Page;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** How any RPC is read and answered, whatever it does. */
class RpcTransportTest extends GammaTest {

  private static final String GET_ME = "gamma.web.v1.MeService/GetMe";
  private static final String SET_AVATAR = "gamma.web.v1.MeService/SetAvatar";
  private static final String UPDATE_ME = "gamma.web.v1.MeService/UpdateMe";
  private static final String CREATE_POST = "gamma.web.v1.PostService/CreatePost";
  private static final String PROTO = "application/proto";
  private static final String JSON = "application/json";

  private static final int MOST_BYTES = 256 * 1024;
  private static final int MOST_BYTES_WITH_A_FILE = 3 * 1024 * 1024;

  @Test
  void aProtoCallIsAnsweredWithProtoWhateverIsAccepted() {
    var alice = signIn(given.member("alice"));
    var me = alice.rpc(MeServiceRpc.class).getMe(GetMeRequest.getDefaultInstance());

    var answer =
        alice.send(
            alice
                .rpcRequest(GET_ME, new byte[0], "Application/Proto")
                .header("Accept", JSON)
                .header("Content-Encoding", "IDENTITY")
                .build());

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.header("Content-Type")).isEqualTo(PROTO);
    assertThat(answer.header("Cache-Control")).isEqualTo("no-store");
    assertThat(answer.header("Content-Length")).isEqualTo("" + me.getSerializedSize());
    assertThat(answer.body()).isEqualTo(new String(me.toByteArray(), UTF_8));
  }

  @Test
  void aJsonCallIsAnsweredWithCompactJson() {
    var admin = signIn(given.admin("root"));

    var answer =
        admin.send(
            admin
                .rpcRequest(
                    CREATE_POST,
                    "{\"svName\":\"Ordförande\",\"enName\":\"Chairman\"}".getBytes(UTF_8),
                    "application/json; charset=utf-8")
                .header("Accept", PROTO)
                .build());

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.header("Content-Type")).isEqualTo(JSON);
    assertThat(answer.header("Cache-Control")).isEqualTo("no-store");
    var post =
        admin
            .rpc(PostServiceRpc.class)
            .listPosts(ListPostsRequest.getDefaultInstance())
            .getPosts(0);
    assertThat(post.getSvName()).isEqualTo("Ordförande");
    assertThat(answer.body()).isEqualTo("{\"id\":\"" + post.getId() + "\"}");
  }

  @Test
  void onlyProtoAndJsonAreUnderstood() {
    var alice = signIn(given.member("alice"));

    var grpc = call(alice, GET_ME, new byte[0], "application/grpc+proto");
    var untyped =
        alice.send(
            HttpRequest.newBuilder(
                    alice.rpcRequest(GET_ME, new byte[0], PROTO).build(),
                    (name, value) -> !name.equalsIgnoreCase("Content-Type"))
                .build());

    assertThat(grpc.status()).isEqualTo(415);
    assertThat(grpc.body())
        .isEqualTo(
            "{\"code\":\"unknown\",\"message\":\"Calls must be application/proto or application/json\"}");
    assertThat(untyped.status()).isEqualTo(415);
    assertThat(untyped.body()).isEqualTo(grpc.body());
  }

  @Test
  void compressedCallsAreNotSupported() {
    var alice = signIn(given.member("alice"));

    var answer =
        alice.send(
            alice
                .rpcRequest(GET_ME, new byte[0], PROTO)
                .header("Content-Encoding", "gzip")
                .build());

    assertThat(answer.status()).isEqualTo(501);
    assertThat(answer.body())
        .isEqualTo(
            "{\"code\":\"unimplemented\",\"message\":\"Compressed calls are not supported\"}");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "gamma.web.v1.MeService/GetMeAgain",
        "gamma.web.v1.MeService/getMe",
        "gamma.web.v1.NoService/GetMe",
        "MeService/GetMe"
      })
  void aMethodThatDoesNotExistIsUnimplemented(String method) {
    var answer = call(signIn(given.member("alice")), method, new byte[0], PROTO);

    assertThat(answer.status()).isEqualTo(404);
    assertThat(answer.header("Cache-Control")).isEqualTo("no-store");
    assertThat(answer.body())
        .isEqualTo("{\"code\":\"unimplemented\",\"message\":\"No such method\"}");
  }

  @Test
  void nobodyIsToldWhichMethodsExist() {
    var answer = call(browser(), "gamma.web.v1.MeService/GetMeAgain", new byte[0], PROTO);

    assertThat(answer.status()).isEqualTo(401);
    assertThat(answer.body()).contains("\"code\":\"unauthenticated\"");
  }

  @Test
  void aMessageThatCannotBeReadIsNotExecuted() {
    var admin = signIn(given.admin("root"));

    var brokenProto = call(admin, CREATE_POST, new byte[] {0}, PROTO);
    var brokenJson = call(admin, CREATE_POST, "{".getBytes(UTF_8), JSON);
    var unknownField =
        call(
            admin,
            CREATE_POST,
            "{\"svName\":\"a\",\"enName\":\"b\",\"unknown\":1}".getBytes(UTF_8),
            JSON);

    for (var answer : new Page[] {brokenProto, brokenJson, unknownField}) {
      assertThat(answer.status()).isEqualTo(400);
      assertThat(answer.body())
          .isEqualTo(
              "{\"code\":\"invalid_argument\",\"message\":\"The request could not be read\"}");
    }
    assertThat(posts()).isZero();
  }

  @Test
  void aCallMaySend256KibibytesAndNoMore() {
    var alice = signIn(given.member("alice"));

    var most = call(alice, GET_ME, messageOf(MOST_BYTES), PROTO);
    var tooMuch = call(alice, GET_ME, messageOf(MOST_BYTES + 1), PROTO);

    assertThat(most.status()).isEqualTo(200);
    assertTooLarge(tooMuch);
  }

  @Test
  void theLimitHoldsWithoutAContentLength() {
    var alice = signIn(given.member("alice"));

    assertThat(alice.send(chunked(alice, GET_ME, MOST_BYTES)).status()).isEqualTo(200);
    assertTooLarge(alice.send(chunked(alice, GET_ME, MOST_BYTES + 1)));
  }

  @Test
  void onlyACallWithAFileMaySend3Mebibytes() {
    var alice = signIn(given.member("alice"));

    var most = call(alice, SET_AVATAR, messageOf(MOST_BYTES_WITH_A_FILE), PROTO);
    var tooMuch = alice.send(chunked(alice, SET_AVATAR, MOST_BYTES_WITH_A_FILE + 1));

    assertThat(most.status()).as("read, and then refused as no image").isEqualTo(400);
    assertThat(most.body()).contains("Failed to upload avatar.");
    assertTooLarge(tooMuch);
  }

  @Test
  void aNulCharacterIsRefusedBeforeItReachesTheDatabase() {
    var alice = given.member("alice");
    var browser = signIn(alice);
    var request =
        UpdateMeRequest.newBuilder()
            .setNick("a\0b")
            .setFirstName("Test")
            .setLastName("Person")
            .setLanguage("EN")
            .build();

    var refused = refused(() -> browser.rpc(MeServiceRpc.class).updateMe(request));

    assertThat(refused.status()).isEqualTo(400);
    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.text()).isEqualTo("The request has characters that can't be saved");
    assertThat(nick(alice.uuid())).isEqualTo("alice");
  }

  @ParameterizedTest
  @ValueSource(strings = {"a\\u0000b", "a\\ud800b", "\\udc00", "a\\ud800"})
  void halfASurrogatePairIsRefusedToo(String nick) {
    var alice = given.member("alice");

    var answer =
        call(
            signIn(alice),
            UPDATE_ME,
            ("{\"nick\":\""
                    + nick
                    + "\",\"firstName\":\"T\",\"lastName\":\"P\",\"language\":\"EN\"}")
                .getBytes(UTF_8),
            JSON);

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.body()).contains("invalid_argument", "The request has characters that can");
    assertThat(nick(alice.uuid())).isEqualTo("alice");
  }

  @Test
  void textInsideNestedMessagesIsCheckedToo() {
    var request =
        UpdateMyPostNamesRequest.newBuilder()
            .setGroupId("not a group")
            .addPosts(MyPostName.newBuilder().setPostId("p"))
            .addPosts(MyPostName.newBuilder().setPostId("p").setLoadedUnofficialPostName("\0"))
            .build();

    var answer =
        call(
            signIn(given.member("alice")),
            "gamma.web.v1.GroupsService/UpdateMyPostNames",
            request.toByteArray(),
            PROTO);

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.body()).contains("invalid_argument", "The request has characters that can");
  }

  @Test
  void emojiAreText() {
    var alice = given.member("alice");

    signIn(alice)
        .rpc(MeServiceRpc.class)
        .updateMe(
            UpdateMeRequest.newBuilder()
                .setNick("Räka 🐟")
                .setFirstName("Test")
                .setLastName("Person")
                .setLanguage("EN")
                .build());

    assertThat(nick(alice.uuid())).isEqualTo("Räka 🐟");
  }

  @Test
  void aNameThatIsNotGivenIsRefusedAsAFieldOfTheForm() {
    var refused =
        refused(() ->
            signIn(given.admin("root"))
                .rpc(PostServiceRpc.class)
                .createPost(CreatePostRequest.getDefaultInstance()));

    assertThat(refused.status()).isEqualTo(400);
    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.text()).isEqualTo("Some fields are not valid");
    assertThat(refused.fields()).hasSizeGreaterThan(1);
  }

  private static void assertTooLarge(Page answer) {
    assertThat(answer.status()).isEqualTo(413);
    assertThat(answer.body())
        .isEqualTo("{\"code\":\"resource_exhausted\",\"message\":\"The request is too large\"}");
  }

  private static Page call(Browser browser, String method, byte[] body, String contentType) {
    return browser.send(browser.rpcRequest(method, body, contentType).build());
  }

  private static HttpRequest chunked(Browser browser, String method, int size) {
    return browser
        .rpcRequest(method, new byte[0], PROTO)
        .POST(BodyPublishers.fromPublisher(BodyPublishers.ofByteArray(messageOf(size))))
        .build();
  }

  /** A message of exactly this size, that is one bytes field and valid for every method. */
  private static byte[] messageOf(int size) {
    int content = size;
    byte[] message;
    do {
      message =
          SetAvatarRequest.newBuilder()
              .setImage(ByteString.copyFrom(new byte[--content]))
              .build()
              .toByteArray();
    } while (message.length > size);
    assertThat(message).hasSize(size);
    return message;
  }

  private int posts() {
    return count("g_post");
  }

  private String nick(java.util.UUID user) {
    return db.queryForObject("SELECT nick FROM g_user WHERE user_id=?", String.class, user);
  }
}
