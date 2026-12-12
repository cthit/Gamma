package it.chalmers.gamma.app;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.Utf8Entry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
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
          "org/springframework/jdbc/",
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
  void directoryReadModelsAreIndependentOfWriteServicesAndRepositories() throws Exception {
    var writes =
        Pattern.compile(
            "it/chalmers/gamma/app/(?:[\\w/]+(?:Facade|Repository)|group/domain/(?:Group|GroupMember)|user/domain/GammaUser)\\b");
    var violations = new ArrayList<String>();
    int checked = 0;
    for (var path : applicationClasses()) {
      if (!path.getParent().endsWith("app/directory")) continue;
      checked++;
      for (var entry : ClassFile.of().parse(path).constantPool()) {
        if (entry instanceof Utf8Entry text && writes.matcher(text.stringValue()).find()) {
          violations.add(path.getFileName() + " -> " + text.stringValue());
        }
      }
    }
    assertTrue(checked > 0);
    assertTrue(violations.isEmpty(), () -> String.join("\n", violations));
  }

  private static List<Path> applicationClasses() throws Exception {
    var classes = new ArrayList<Path>();
    for (String directory :
        System.getProperty("gamma.application.classes").split(java.io.File.pathSeparator)) {
      var root = Path.of(directory, "it/chalmers/gamma/app");
      try (var files = Files.walk(root)) {
        var found = files.filter(path -> path.toString().endsWith(".class")).toList();
        assertTrue(!found.isEmpty(), directory);
        classes.addAll(found);
      }
    }
    return classes;
  }
}
