package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.SignInSetupAuthentication;

import static java.util.Map.entry;

import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectStreamClass;
import java.util.Map;
import org.springframework.core.serializer.Deserializer;
import org.springframework.util.ClassUtils;

/**
 * Reads what Java wrote to a session, also when the class has moved to another package since.
 *
 * <p>A session is stored with the full names of the classes in it. Move or rename one of them and
 * add its old name here. Someone who signed in before the upgrade can then go on after it.
 */
final class StoredClasses implements Deserializer<Object> {

  static final Map<String, String> MOVED =
      Map.ofEntries(
          moved(
              "security.signin.SignInSetupAuthenticationToken",
              "signin.SignInSetupAuthenticationToken"),
          moved(
              "security.authentication.SignInSetupAuthentication",
              "access.SignInSetupAuthentication"),
          moved(
              "security.authentication.SignInSetupAuthentication$Reason",
              "access.SignInSetupAuthentication$Reason"),
          moved("security.signin.PendingEmailCode", "signin.PendingEmailCode"),
          moved("app.signin.EmailSignInCodes$SentCode", "signin.EmailSignInCodes$SentCode"),
          moved("app.signin.EmailSignInCodes$MailedCode", "signin.EmailSignInCodes$MailedCode"),
          moved("security.signin.PageRedirects$Continuation", "signin.PageRedirects$Continuation"),
          moved(
              "security.signin.TotpAuthenticationRequestToken",
              "signin.TotpAuthenticationRequestToken"),
          moved(
              "security.signin.EmailCodeAuthenticationRequestToken",
              "signin.EmailCodeAuthenticationRequestToken"),
          moved(
              "security.signin.RecoveryKeyAuthenticationRequestToken",
              "signin.RecoveryKeyAuthenticationRequestToken"),
          moved("app.signin.domain.TotpSecret", "signin.TotpSecret"),
          moved("app.signin.domain.RecoveryKey", "signin.RecoveryKey"),
          moved("adapter.primary.rpc.security.SessionOwned", "signin.methods.SessionOwned"),
          moved("adapter.primary.rpc.security.PendingTotp", "signin.methods.PendingTotp"),
          moved(
              "adapter.primary.rpc.security.PendingRecoveryKey",
              "signin.methods.PendingRecoveryKey"),
          moved(
              "adapter.primary.rpc.security.PendingRecoveryKey$Purpose",
              "signin.methods.PendingRecoveryKey$Purpose"));

  private static Map.Entry<String, String> moved(String from, String to) {
    return entry("it.chalmers.gamma." + from, "it.chalmers.gamma." + to);
  }

  private final ClassLoader classLoader;

  StoredClasses(ClassLoader classLoader) {
    this.classLoader = classLoader;
  }

  @Override
  public Object deserialize(InputStream stored) throws IOException {
    try (var objects =
        new ObjectInputStream(stored) {
          @Override
          protected Class<?> resolveClass(ObjectStreamClass written) throws ClassNotFoundException {
            String name = written.getName();
            return ClassUtils.forName(MOVED.getOrDefault(name, name), classLoader);
          }
        }) {
      return objects.readObject();
    } catch (ClassNotFoundException gone) {
      throw new IOException(gone);
    }
  }
}
