package it.chalmers.gamma;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.Utf8Entry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class ModuleBoundaryTest {
  private static final Pattern ADAPTER = Pattern.compile("it/chalmers/gamma/adapter/[\\w/$]+");

  private static final Pattern TYPE = Pattern.compile("it/chalmers/gamma/[\\w/$]+");

  private static final Map<String, String> PUBLISHED =
      Map.of(
          "directory", "it/chalmers/gamma/app/directory/",
          "data-deletion", "it/chalmers/gamma/app/datadeletion/");

  private static final Pattern REPOSITORY =
      Pattern.compile("it/chalmers/gamma/app/[\\w/]+Repository\\b");

  @Test
  void aModuleReachesAnotherModuleOnlyThroughItsContracts() throws Exception {
    assertEquals(
        Set.of("identity", "directory", "oauth-clients", "consent", "data-deletion", "app"),
        modules().keySet());
    assertEquals(Set.of(), references(ADAPTER, Set.of()));
  }

  @Test
  void onlyTheShellUsesAnotherModulesRepository() throws Exception {
    assertEquals(Set.of(), references(REPOSITORY, Set.of("app")));
  }

  @Test
  void aModuleUsesOnlyWhatAnotherModulePublishes() throws Exception {
    var violations = new TreeSet<String>();
    for (String use : references(TYPE, Set.of("app"))) {
      var parts = use.split(" ");
      var published = PUBLISHED.get(parts[3]);
      if (published == null
          || !parts[4].startsWith(published)
          || parts[4].indexOf('/', published.length()) >= 0) violations.add(use);
    }
    assertTrue(modules().keySet().containsAll(PUBLISHED.keySet()));
    assertEquals(Set.of(), violations);
  }

  private static Set<String> references(Pattern pattern, Set<String> exempt) throws Exception {
    var modules = modules();
    var violations = new TreeSet<String>();
    int checked = 0;
    for (var module : modules.entrySet()) {
      if (exempt.contains(module.getKey())) continue;
      for (Path root : module.getValue()) {
        for (Path path : classes(root)) {
          checked++;
          for (var entry : ClassFile.of().parse(path).constantPool()) {
            if (!(entry instanceof Utf8Entry text)) continue;
            var references = pattern.matcher(text.stringValue());
            while (references.find()) {
              var owner = owner(modules, references.group());
              if (owner != null && !owner.equals("app") && !owner.equals(module.getKey())) {
                violations.add(
                    module.getKey()
                        + " "
                        + root.relativize(path)
                        + " -> "
                        + owner
                        + " "
                        + references.group());
              }
            }
          }
        }
      }
    }
    assertTrue(checked > 400, "Only " + checked + " classes were checked");
    return violations;
  }

  private static String owner(Map<String, List<Path>> modules, String type) {
    for (var module : modules.entrySet()) {
      for (Path root : module.getValue()) {
        if (Files.exists(root.resolve(type + ".class"))) return module.getKey();
      }
    }
    return null;
  }

  private static List<Path> classes(Path root) throws Exception {
    try (var files = Files.walk(root)) {
      return files.filter(path -> path.toString().endsWith(".class")).toList();
    }
  }

  private static Map<String, List<Path>> modules() {
    var modules = new LinkedHashMap<String, List<Path>>();
    for (String module : System.getProperty("gamma.module.classes").split(",")) {
      var parts = module.split("=", 2);
      var roots = new ArrayList<Path>();
      for (String root : parts[1].split(File.pathSeparator)) {
        if (Files.isDirectory(Path.of(root))) roots.add(Path.of(root));
      }
      assertTrue(!roots.isEmpty(), parts[0]);
      modules.put(parts[0], roots);
    }
    return modules;
  }
}
