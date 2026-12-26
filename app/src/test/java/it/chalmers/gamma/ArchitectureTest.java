package it.chalmers.gamma;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Gamma is one module with one package per feature. There is one rule: a package may only use the
 * packages before it in {@link #PACKAGES}. So a feature can be read, changed and tested without
 * reading what comes after it.
 */
public class ArchitectureTest {

  static final List<String> PACKAGES =
      List.of(
          "platform",
          "access",
          "mail",
          "images",
          "people",
          "groups",
          "directory",
          "signin",
          "deletion",
          "accounts",
          "registration",
          "clients",
          "oauth",
          "web",
          "bootstrap");

  private static final Pattern USE = Pattern.compile("it\\.chalmers\\.gamma\\.([a-z]+)\\.");

  @Test
  void aPackageOnlyUsesPackagesBeforeIt() throws IOException {
    var wrong = new TreeSet<String>();
    for (var source : sources().entrySet()) {
      var uses = USE.matcher(source.getValue());
      while (uses.find()) {
        String used = uses.group(1);
        if (used.equals("rpc")) {
          continue;
        }
        if (PACKAGES.indexOf(used) > PACKAGES.indexOf(packageOf(source.getKey()))) {
          wrong.add(source.getKey() + " uses " + used);
        }
      }
    }
    assertThat(wrong).isEmpty();
  }

  @Test
  void everyPackageHasItsPlace() throws IOException {
    assertThat(sources().keySet().stream().map(ArchitectureTest::packageOf).distinct().toList())
        .containsExactlyInAnyOrderElementsOf(PACKAGES);
  }

  @Test
  void everyPackageSaysWhatItIsFor() throws IOException {
    var files = sources().keySet();
    assertThat(files.stream().map(Path::getParent).distinct())
        .allMatch(directory -> files.contains(directory.resolve("package-info.java")));
  }

  /** So the public classes of a package are what it offers to the others. */
  @Test
  void aClassIsOnlyPublicIfAnotherPackageUsesIt() throws IOException {
    var main = sources();
    var all = new TreeMap<>(main);
    all.putAll(sources(Path.of("src/test/java/it/chalmers/gamma")));
    var needless = new TreeSet<Path>();
    for (var source : main.keySet()) {
      if (packageOf(source).equals("platform") || !isPublic(source, main.get(source))) continue;
      var name = Pattern.compile("\\b" + simpleName(source) + "\\b");
      boolean used =
          all.entrySet().stream()
              .filter(other -> !other.getKey().equals(source))
              .anyMatch(other ->
                  other.getKey().getParent().equals(source.getParent())
                      // A method of a public class may answer with it.
                      ? isPublic(other.getKey(), other.getValue())
                          && name.matcher(other.getValue()).find()
                      : other.getValue().contains("it.chalmers.gamma." + className(source)));
      if (!used) needless.add(source);
    }
    assertThat(needless).isEmpty();
  }

  private static boolean isPublic(Path source, String text) {
    return Pattern.compile(
            "(?m)^public .*\\b(class|record|enum|interface) " + simpleName(source) + "\\b")
        .matcher(text)
        .find();
  }

  private static String simpleName(Path source) {
    return source.getFileName().toString().replace(".java", "");
  }

  private static String className(Path source) {
    return source.toString().replace(".java", "").replace('/', '.');
  }

  static String packageOf(Path source) {
    return source.getName(0).toString();
  }

  /** The text of every production class in a feature package, by path below the root package. */
  static Map<Path, String> sources() throws IOException {
    return sources(Path.of("src/main/java/it/chalmers/gamma"));
  }

  private static Map<Path, String> sources(Path root) throws IOException {
    try (var files = Files.walk(root)) {
      return files
          .filter(file -> file.toString().endsWith(".java") && !file.getParent().equals(root))
          .collect(
              Collectors.toMap(
                  root::relativize, ArchitectureTest::read, (a, b) -> a, TreeMap::new));
    }
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }
}
