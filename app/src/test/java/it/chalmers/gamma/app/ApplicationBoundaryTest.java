package it.chalmers.gamma.app;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.Utf8Entry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class ApplicationBoundaryTest {
  private static final String APP = "it/chalmers/gamma/app/";
  private static final Pattern APPLICATION_TYPE = Pattern.compile(APP + "([\\w$/]+)");
  private static final List<String> OUTER_PACKAGES =
      List.of(
          "it/chalmers/gamma/adapter/",
          "it/chalmers/gamma/security/",
          "it/chalmers/gamma/bootstrap/",
          "it/chalmers/gamma/rpc/",
          "org/springframework/security/core/",
          "org/springframework/security/oauth2/",
          "org/springframework/data/",
          "jakarta/servlet/",
          "jakarta/persistence/");

  @Test
  void applicationDoesNotDependOnAdaptersOrTransportTypes() throws Exception {
    var violations = new ArrayList<String>();
    for (Path path : applicationClasses()) {
      for (var entry : ClassFile.of().parse(path).constantPool()) {
        if (entry instanceof Utf8Entry text
            && OUTER_PACKAGES.stream().anyMatch(text.stringValue()::contains)) {
          violations.add(path.getFileName() + " -> " + text.stringValue());
        }
      }
    }
    assertTrue(violations.isEmpty(), () -> String.join("\n", violations));
  }

  @Test
  void domainDependenciesAreAcyclicAndExcludeApplicationServices() throws Exception {
    Map<String, Set<String>> dependencies = new HashMap<>();
    for (Path path : applicationClasses()) {
      var model = ClassFile.of().parse(path);
      String source = model.thisClass().asInternalName();
      String context = domainContext(source.substring(APP.length()));
      if (context == null) continue;

      for (var entry : model.constantPool()) {
        if (!(entry instanceof Utf8Entry text)) continue;
        var types = APPLICATION_TYPE.matcher(text.stringValue());
        while (types.find()) {
          String target = domainContext(types.group(1));
          assertTrue(target != null, () -> source + " depends on service " + types.group(1));
          if (!context.equals(target)) {
            dependencies.computeIfAbsent(context, key -> new HashSet<>()).add(target);
          }
        }
      }
    }
    assertFalse(dependencies.isEmpty(), "Expected to find dependencies between domains");
    Set<String> checked = new HashSet<>();
    for (String context : dependencies.keySet()) {
      checkAcyclic(context, dependencies, new ArrayList<>(), checked);
    }
  }

  private static void checkAcyclic(
      String context,
      Map<String, Set<String>> dependencies,
      List<String> path,
      Set<String> checked) {
    if (checked.contains(context)) return;
    int start = path.indexOf(context);
    if (start >= 0) {
      fail(
          "Circular domain dependency: "
              + String.join(" -> ", path.subList(start, path.size()))
              + " -> "
              + context);
    }
    path.add(context);
    for (String target : dependencies.getOrDefault(context, Set.of())) {
      checkAcyclic(target, dependencies, path, checked);
    }
    path.removeLast();
    checked.add(context);
  }

  private static String domainContext(String type) {
    if (type.equals("Tokens") || type.startsWith("Tokens$")) return "common";
    String context = type.split("/", 2)[0];
    return type.contains("/domain/") || context.equals("common") || context.equals("validation")
        ? context
        : null;
  }

  private static List<Path> applicationClasses() throws Exception {
    Path root = Path.of(Tokens.class.getResource("Tokens.class").toURI()).getParent();
    try (var files = Files.walk(root)) {
      var classes = files.filter(path -> path.toString().endsWith(".class")).toList();
      assertTrue(classes.contains(root.resolve("Tokens.class")));
      return classes;
    }
  }
}
