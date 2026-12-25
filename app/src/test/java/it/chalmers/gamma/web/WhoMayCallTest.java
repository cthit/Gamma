package it.chalmers.gamma.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.Descriptors.FileDescriptor;
import com.google.protobuf.Empty;
import com.google.protobuf.Message;
import it.chalmers.gamma.rpc.v1.GetConsentRequest;
import it.chalmers.gamma.rpc.v1.GetGroupRequest;
import it.chalmers.gamma.rpc.v1.GetMeRequest;
import it.chalmers.gamma.rpc.v1.GetSearchIndexRequest;
import it.chalmers.gamma.rpc.v1.GetSessionRequest;
import it.chalmers.gamma.rpc.v1.GetSignInSetupRequest;
import it.chalmers.gamma.rpc.v1.ListAdminsRequest;
import it.chalmers.gamma.rpc.v1.ListApiKeysRequest;
import it.chalmers.gamma.rpc.v1.ListPostsRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * Calls every RPC as every kind of caller and compares who got through with {@code
 * who-may-call.txt}. A new RPC, or a changed access rule, is one changed line in that file.
 */
class WhoMayCallTest extends GammaTest {

  private static final Path EXPECTED = Path.of("src/test/resources/who-may-call.txt");
  private static final Path ACTUAL = Path.of("build/who-may-call.txt");

  private static final int WIDTH = 23;

  private enum Caller {
    NOBODY(test -> test.browser()),
    MUST_ENTER_EMAIL_CODE(test -> test.signIn(test.member(), Duration.ZERO, Factor.PASSWORD)),
    MUST_ENTER_TOTP(test -> {
      var member = test.member();
      test.db.update(
          "INSERT INTO g_user_totp(user_id,secret,last_used_time_step,created_at) VALUES(?,'x',0,now())",
          member.uuid());
      return test.signIn(member, Duration.ZERO, Factor.PASSWORD);
    }),
    SETTING_UP(test -> {
      var browser = test.browser();
      var link = test.given.adminRecoveryLink(test.member());
      assertThat(browser.post("/admin-recovery", "token", link).location())
          .endsWith("/sign-in-setup");
      return browser;
    }),
    MEMBER(test -> test.signIn(test.member())),
    MEMBER_EARLIER(test -> test.signedInEarlier(test.member())),
    PASSWORDLESS_EARLIER(test -> {
      var member = test.member();
      test.given.passkey(member);
      test.given.noPassword(member);
      return test.signedInEarlier(member);
    }),
    ADMIN(test -> test.signIn(test.given.admin(test.nextCid()))),
    ADMIN_EARLIER(test -> test.signedInEarlier(test.given.admin(test.nextCid())));

    private final Function<WhoMayCallTest, Browser> arrive;

    Caller(Function<WhoMayCallTest, Browser> arrive) {
      this.arrive = arrive;
    }
  }

  private int people;

  private String nextCid() {
    int n = this.people++;
    return "cid" + (char) ('a' + n / 676) + (char) ('a' + n / 26 % 26) + (char) ('a' + n % 26);
  }

  private Person member() {
    return this.given.member(nextCid());
  }

  @Test
  void everyRpcAnswersOnlyThoseItIsFor() throws IOException {
    this.given.admin("someadmin");
    var lines = new ArrayList<String>();
    lines.add("RPC");
    for (String method : methods()) lines.add(method);
    int width = lines.stream().mapToInt(String::length).max().orElseThrow() + 2;
    lines.replaceAll(line -> pad(line, width));
    for (Caller caller : Caller.values()) {
      lines.set(0, lines.get(0) + pad(caller.name(), WIDTH));
      var browser = caller.arrive.apply(this);
      for (int i = 1; i < lines.size(); i++) {
        String method = lines.get(i).substring(0, width).trim();
        String answer = answer(browser, method);
        lines.set(i, lines.get(i) + pad(answer, WIDTH));
        boolean mayHaveChangedTheSession = answer.equals("yes") || answer.startsWith("/login?");
        if (mayHaveChangedTheSession) browser = caller.arrive.apply(this);
      }
    }
    var table = lines.stream().map(String::stripTrailing).toList();
    Files.write(ACTUAL, table);
    assertThat(table)
        .as("Who may call what. If the change is intended, copy app/%s to app/%s", ACTUAL, EXPECTED)
        .isEqualTo(Files.readAllLines(EXPECTED));
  }

  private static String answer(Browser browser, String method) {
    try {
      browser.call("gamma.web.v1." + method, Empty.getDefaultInstance(), anyMessage());
      return "yes";
    } catch (Refused refused) {
      if (refused.location() != null) return refused.location().replaceAll("return-to=.*", "...");
      if (refused.text().equals("You are not authorized to view this page.")) return "no";
      return "yes";
    }
  }

  private static Message anyMessage() {
    return Empty.getDefaultInstance();
  }

  private static List<String> methods() {
    return files().stream()
        .flatMap(file -> file.getServices().stream())
        .flatMap(service -> service.getMethods().stream())
        .map(method -> method.getService().getName() + "/" + method.getName())
        .toList();
  }

  private static List<FileDescriptor> files() {
    return List.of(
        GetSessionRequest.getDescriptor().getFile(),
        GetConsentRequest.getDescriptor().getFile(),
        GetMeRequest.getDescriptor().getFile(),
        GetSignInSetupRequest.getDescriptor().getFile(),
        ListPostsRequest.getDescriptor().getFile(),
        GetGroupRequest.getDescriptor().getFile(),
        GetSearchIndexRequest.getDescriptor().getFile(),
        ListApiKeysRequest.getDescriptor().getFile(),
        ListAdminsRequest.getDescriptor().getFile());
  }

  private static String pad(String text, int width) {
    return text + " ".repeat(Math.max(1, width - text.length()));
  }
}
