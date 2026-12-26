package it.chalmers.gamma.signin;

import static java.util.Map.entry;
import static java.util.stream.Collectors.toMap;

import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.io.OutputStream;
import java.util.Map;
import org.springframework.core.serializer.Deserializer;
import org.springframework.core.serializer.Serializer;
import org.springframework.util.ClassUtils;

final class StoredClasses implements Serializer<Object>, Deserializer<Object> {

  private static final Map<String, String> STORED_NAME_BY_CLASS =
      Map.ofEntries(
          stored(
              "signin.SignInSetupAuthenticationToken",
              "security.signin.SignInSetupAuthenticationToken"),
          stored(
              "access.SignInSetupAuthentication",
              "security.authentication.SignInSetupAuthentication"),
          stored(
              "access.SignInSetupAuthentication$Reason",
              "security.authentication.SignInSetupAuthentication$Reason"),
          stored("signin.PendingEmailCode", "security.signin.PendingEmailCode"),
          stored("signin.SentCode", "app.signin.EmailSignInCodes$SentCode"),
          stored("signin.ReturnTo$Continuation", "security.signin.PageRedirects$Continuation"),
          stored("signin.TotpSecret", "app.signin.domain.TotpSecret"),
          stored("signin.RecoveryKey", "app.signin.domain.RecoveryKey"),
          stored("signin.methods.SessionOwned", "adapter.primary.rpc.security.SessionOwned"),
          stored("signin.methods.PendingTotp", "adapter.primary.rpc.security.PendingTotp"),
          stored(
              "signin.methods.PendingRecoveryKey",
              "adapter.primary.rpc.security.PendingRecoveryKey"),
          stored(
              "signin.methods.PendingRecoveryKey$Purpose",
              "adapter.primary.rpc.security.PendingRecoveryKey$Purpose"));

  private static final Map<String, String> CLASS_BY_STORED_NAME =
      STORED_NAME_BY_CLASS.entrySet().stream()
          .collect(toMap(Map.Entry::getValue, Map.Entry::getKey));

  private static Map.Entry<String, String> stored(String name, String storedName) {
    return entry("it.chalmers.gamma." + name, "it.chalmers.gamma." + storedName);
  }

  private final ClassLoader classLoader;

  StoredClasses(ClassLoader classLoader) {
    this.classLoader = classLoader;
  }

  @Override
  public void serialize(Object value, OutputStream target) throws IOException {
    var objects =
        new ObjectOutputStream(target) {
          private boolean nextUtfIsClassName;

          @Override
          protected void writeClassDescriptor(ObjectStreamClass descriptor) throws IOException {
            nextUtfIsClassName = true;
            super.writeClassDescriptor(descriptor);
          }

          @Override
          public void writeUTF(String text) throws IOException {
            super.writeUTF(
                nextUtfIsClassName ? STORED_NAME_BY_CLASS.getOrDefault(text, text) : text);
            nextUtfIsClassName = false;
          }
        };
    objects.writeObject(value);
    objects.flush();
  }

  @Override
  public Object deserialize(InputStream stored) throws IOException {
    try (var objects =
        new ObjectInputStream(stored) {
          private boolean nextUtfIsClassName;

          @Override
          protected ObjectStreamClass readClassDescriptor()
              throws IOException, ClassNotFoundException {
            nextUtfIsClassName = true;
            return super.readClassDescriptor();
          }

          @Override
          public String readUTF() throws IOException {
            String text = super.readUTF();
            if (!nextUtfIsClassName) return text;
            nextUtfIsClassName = false;
            return CLASS_BY_STORED_NAME.getOrDefault(text, text);
          }

          @Override
          protected Class<?> resolveClass(ObjectStreamClass written) throws ClassNotFoundException {
            return ClassUtils.forName(written.getName(), classLoader);
          }
        }) {
      return objects.readObject();
    } catch (ClassNotFoundException gone) {
      throw new IOException(gone);
    }
  }
}
