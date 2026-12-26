package it.chalmers.gamma.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.DescriptorProtos.FileDescriptorSet;
import com.google.protobuf.Empty;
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
      test.given.authenticatorApp(member);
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
    var methods = methods();
    String prefix = "gamma.web.v1.";
    for (String method : methods) {
      lines.add(method.startsWith(prefix) ? method.substring(prefix.length()) : method);
    }
    int width = lines.stream().mapToInt(String::length).max().orElseThrow() + 2;
    lines.replaceAll(line -> pad(line, width));
    for (Caller caller : Caller.values()) {
      lines.set(0, lines.get(0) + pad(caller.name(), WIDTH));
      var browser = caller.arrive.apply(this);
      for (int i = 1; i < lines.size(); i++) {
        String method = methods.get(i - 1);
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
      browser.call(method, Empty.getDefaultInstance(), Empty.getDefaultInstance());
      return "yes";
    } catch (Refused refused) {
      if (refused.status() == 401
          && refused.code().equals("unauthenticated")
          && refused.location() != null) {
        return refused.location().replaceAll("return-to=.*", "...");
      }
      if (refused.status() == 403 && refused.code().equals("permission_denied")) return "no";
      // An empty request can reach the handler and fail validation or refer to missing data.
      boolean reachedHandler =
          switch (refused.status()) {
            case 400 ->
                refused.code().equals("invalid_argument")
                    || refused.code().equals("failed_precondition");
            case 404 -> refused.code().equals("not_found");
            case 409 -> refused.code().equals("aborted");
            default -> false;
          };
      if (reachedHandler) return "yes";
      throw new AssertionError("Unexpected response from " + method, refused);
    }
  }

  private static List<String> methods() throws IOException {
    var names = new ArrayList<String>();
    try (var input = WhoMayCallTest.class.getResourceAsStream("/descriptor-set.binpb")) {
      assertThat(input).as("Protobuf descriptor set from generateProto").isNotNull();
      for (var file : FileDescriptorSet.parseFrom(input).getFileList()) {
        if (file.getPackage().startsWith("google.")) continue;
        for (var service : file.getServiceList()) {
          for (var method : service.getMethodList()) {
            names.add(file.getPackage() + "." + service.getName() + "/" + method.getName());
          }
        }
      }
    }
    return names.stream().sorted().toList();
  }

  private static String pad(String text, int width) {
    return text + " ".repeat(Math.max(1, width - text.length()));
  }
}
