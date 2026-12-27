package it.chalmers.gamma;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodTree;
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
          "signin",
          "deletion",
          "accounts",
          "directory",
          "registration",
          "clients",
          "oauth",
          "web",
          "bootstrap");

  private static final Path JAVA = Path.of("src/main/java");
  private static final Path MAIN = JAVA.resolve("it/chalmers/gamma");
  private static final Path TEST = Path.of("src/test/java/it/chalmers/gamma");
  private static final Path GENERATED_RPC = Path.of("build/generated/sources/rpc/java/main");
  private static final String ROOT = "it.chalmers.gamma.";

  static boolean mayUse(String source, String used) {
    int dependency = DEPENDENCY_ORDER.indexOf(used);
    return dependency >= 0 && dependency <= DEPENDENCY_ORDER.indexOf(source);
  }

  @Test
  void aPackageOnlyUsesPackagesBeforeIt() throws IOException {
    var wrong = new TreeSet<String>();
    for (var source : parse(MAIN)) {
      for (var name : source.qualifiedNames()) {
        var used = name.substring(ROOT.length()).split("\\.", 2)[0];
        if (used.equals("rpc")) continue;
        if (!mayUse(packageOf(source.path()), used)) {
          wrong.add(source.path() + " uses " + used);
        }
      }
    }
    assertThat(wrong).isEmpty();
  }

  @Test
  void everyPackageHasItsPlace() throws IOException {
    var files = pathsBelow(JAVA);
    assertThat(files)
        .filteredOn(path -> !path.startsWith(MAIN) || path.getParent().equals(MAIN))
        .containsExactlyInAnyOrder(
            MAIN.resolve("GammaApplication.java"), MAIN.resolve("JobScheduling.java"));
    assertThat(
            files.stream()
                .filter(path -> !path.getParent().equals(MAIN))
                .map(MAIN::relativize)
                .map(ArchitectureTest::packageOf)
                .distinct()
                .toList())
        .containsExactlyInAnyOrderElementsOf(DEPENDENCY_ORDER);
  }

  @Test
  void declaredPackagesMatchTheDirectoriesUsedForDependencyChecks() throws IOException {
    for (var source : parse(MAIN)) {
      var directory = JAVA.relativize(MAIN.resolve(source.path()).getParent());
      assertThat(source.packageName())
          .as("%s", source.path())
          .isEqualTo(directory.toString().replace(File.separatorChar, '.'));
    }
  }

  @Test
  void publicTypesAreUsedByAnotherPackageOrReturnedByAPublicMethod() throws IOException {
    var main = parse(MAIN);
    var all = new ArrayList<>(main);
    all.addAll(parse(TEST));
    all.addAll(parse(GENERATED_RPC));
    var needless = new TreeSet<Path>();
    for (var source : main) {
      if (!source.isPublic()) continue;
      if (all.stream().noneMatch(other -> other.uses(source))) {
        needless.add(source.path());
      }
    }
    assertThat(needless).isEmpty();
  }

  private record Source(
      Path path,
      String packageName,
      boolean isPublic,
      Set<String> qualifiedNames,
      Set<String> publicReturnTypes) {
    boolean uses(Source other) {
      if (this == other) return false;
      var name = other.path.getFileName().toString().replace(".java", "");
      if (packageName.equals(other.packageName))
        return isPublic && publicReturnTypes.contains(name);
      return qualifiedNames.contains(other.packageName + "." + name);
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
        var qualifiedNames = new HashSet<String>();
        var publicReturnTypes = new HashSet<String>();
        new TreeScanner<Void, Boolean>() {
          @Override
          public Void visitMethod(MethodTree method, Boolean unused) {
            if (method.getModifiers().getFlags().contains(Modifier.PUBLIC)) {
              scan(method.getReturnType(), true);
            }
            return super.visitMethod(method, false);
          }

          @Override
          public Void visitIdentifier(IdentifierTree node, Boolean inPublicReturnType) {
            if (inPublicReturnType) publicReturnTypes.add(node.getName().toString());
            return null;
          }

          @Override
          public Void visitMemberSelect(MemberSelectTree node, Boolean inPublicReturnType) {
            var name = node.toString();
            if (name.startsWith(ROOT)) qualifiedNames.add(name);
            return super.visitMemberSelect(node, inPublicReturnType);
          }
        }.scan(unit, false);
        boolean isPublic =
            unit.getTypeDecls().stream()
                .anyMatch(type ->
                    type instanceof ClassTree declared
                        && declared.getModifiers().getFlags().contains(Modifier.PUBLIC));
        sources.add(
            new Source(
                path,
                unit.getPackageName().toString(),
                isPublic,
                qualifiedNames,
                publicReturnTypes));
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
      return files.filter(file -> file.toString().endsWith(".java")).toList();
    }
  }
}
