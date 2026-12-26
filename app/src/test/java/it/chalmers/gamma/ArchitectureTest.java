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

  static String packageOf(Path source) {
    return source.getName(0).toString();
  }

  /** The text of every production class in a feature package, by path below the root package. */
  static Map<Path, String> sources() throws IOException {
    var root = Path.of("src/main/java/it/chalmers/gamma");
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
