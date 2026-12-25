package it.chalmers.gamma.security;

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
      Map.ofEntries(entry("it.chalmers.gamma.security.signin.NoneHasMovedYet", "java.lang.Object"));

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
