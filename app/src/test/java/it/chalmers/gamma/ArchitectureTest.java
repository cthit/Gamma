package it.chalmers.gamma;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import javax.lang.model.element.Modifier;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

public class ArchitectureTest {

  private static final List<String> DEPENDENCY_ORDER =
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

  private static final Path MAIN = Path.of("src/main/java/it/chalmers/gamma");
  private static final Path TEST = Path.of("src/test/java/it/chalmers/gamma");
  private static final String ROOT = "it.chalmers.gamma.";

  @Test
  void aPackageOnlyUsesPackagesBeforeIt() throws IOException {
    var wrong = new TreeSet<String>();
    for (var source : parse(MAIN)) {
      for (var name : source.names()) {
        if (!name.startsWith(ROOT)) continue;
        var used = name.substring(ROOT.length()).split("\\.", 2)[0];
        if (DEPENDENCY_ORDER.indexOf(used) > DEPENDENCY_ORDER.indexOf(packageOf(source.path()))) {
          wrong.add(source.path() + " uses " + used);
        }
      }
    }
    assertThat(wrong).isEmpty();
  }

  @Test
  void everyPackageHasItsPlace() throws IOException {
    assertThat(
            pathsBelow(MAIN).stream()
                .map(MAIN::relativize)
                .map(ArchitectureTest::packageOf)
                .distinct()
                .toList())
        .containsExactlyInAnyOrderElementsOf(DEPENDENCY_ORDER);
  }

  @Test
  void declaredPackagesMatchTheDirectoriesUsedForDependencyChecks() throws IOException {
    for (var source : parse(MAIN)) {
      var directory = source.path().getParent().toString().replace(File.separatorChar, '.');
      assertThat(source.packageName()).as("%s", source.path()).isEqualTo(ROOT + directory);
    }
  }

  @Test
  void aClassIsOnlyPublicIfAnotherPackageUsesIt() throws IOException {
    var main = parse(MAIN);
    var all = new ArrayList<>(main);
    all.addAll(parse(TEST));
    var needless = new TreeSet<Path>();
    for (var source : main) {
      if (packageOf(source.path()).equals("platform") || !source.isPublic()) continue;
      if (all.stream().noneMatch(other -> other.uses(source))) {
        needless.add(source.path());
      }
    }
    assertThat(needless).isEmpty();
  }

  private record Source(Path path, String packageName, boolean isPublic, Set<String> names) {
    boolean uses(Source other) {
      if (this == other) return false;
      var name = other.path.getFileName().toString().replace(".java", "");
      if (packageName.equals(other.packageName)) return isPublic && names.contains(name);
      return names.contains(other.packageName + "." + name);
    }
  }

  private static List<Source> parse(Path root) throws IOException {
    var compiler = ToolProvider.getSystemJavaCompiler();
    var sources = new ArrayList<Source>();
    try (var files = compiler.getStandardFileManager(null, null, null)) {
      var paths = pathsBelow(root);
      if (paths.isEmpty()) return sources;
      var inputs = files.getJavaFileObjectsFromPaths(paths);
      var task = (JavacTask) compiler.getTask(null, files, null, null, null, inputs);
      for (var unit : task.parse()) {
        var path = root.toAbsolutePath().relativize(Path.of(unit.getSourceFile().toUri()));
        var names = new HashSet<String>();
        new TreeScanner<Void, Void>() {
          @Override
          public Void visitIdentifier(IdentifierTree node, Void unused) {
            names.add(node.getName().toString());
            return null;
          }

          @Override
          public Void visitMemberSelect(MemberSelectTree node, Void unused) {
            var name = node.toString();
            if (name.startsWith(ROOT)) names.add(name);
            return super.visitMemberSelect(node, unused);
          }
        }.scan(unit, null);
        boolean isPublic =
            unit.getTypeDecls().stream()
                .anyMatch(type ->
                    type instanceof ClassTree declared
                        && declared.getModifiers().getFlags().contains(Modifier.PUBLIC));
        sources.add(new Source(path, unit.getPackageName().toString(), isPublic, names));
      }
    }
    return sources;
  }

  static String packageOf(Path source) {
    return source.getName(0).toString();
  }

  static Map<Path, String> sources() throws IOException {
    var sources = new TreeMap<Path, String>();
    for (var file : pathsBelow(MAIN)) {
      sources.put(MAIN.relativize(file), Files.readString(file));
    }
    return sources;
  }

  private static List<Path> pathsBelow(Path root) throws IOException {
    try (var files = Files.walk(root)) {
      return files
          .filter(file -> file.toString().endsWith(".java") && !file.getParent().equals(root))
          .toList();
    }
  }
}
