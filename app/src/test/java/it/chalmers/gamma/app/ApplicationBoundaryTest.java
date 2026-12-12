package it.chalmers.gamma.app;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.Utf8Entry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ApplicationBoundaryTest {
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
    Path root = Path.of(Tokens.class.getResource("Tokens.class").toURI()).getParent();
    var violations = new ArrayList<String>();
    try (var files = Files.walk(root)) {
      var classes = files.filter(path -> path.toString().endsWith(".class")).toList();
      assertTrue(classes.contains(root.resolve("Tokens.class")));
      for (Path path : classes) {
        for (var entry : ClassFile.of().parse(path).constantPool()) {
          if (entry instanceof Utf8Entry text
              && OUTER_PACKAGES.stream().anyMatch(text.stringValue()::contains)) {
            violations.add(root.relativize(path) + " -> " + text.stringValue());
          }
        }
      }
    }
    assertTrue(violations.isEmpty(), () -> String.join("\n", violations));
  }
}
