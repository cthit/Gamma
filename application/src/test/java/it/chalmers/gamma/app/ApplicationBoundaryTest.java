package it.chalmers.gamma.app;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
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

  @Test
  void readOnlyTransactionsReadOneSnapshot() throws Exception {
    var violations = new ArrayList<String>();
    int checked = 0;
    for (var path : classes("gamma.production.classes", "it/chalmers/gamma")) {
      var type = ClassFile.of().parse(path);
      var declarations = new ArrayList<AttributedElement>(type.methods());
      declarations.add(type);
      for (var declaration : declarations) {
        var transactional =
            declaration.findAttribute(Attributes.runtimeVisibleAnnotations()).stream()
                .flatMap(attribute -> attribute.annotations().stream())
                .filter(annotation ->
                    annotation
                        .classSymbol()
                        .descriptorString()
                        .equals("Lorg/springframework/transaction/annotation/Transactional;"))
                .findFirst();
        if (transactional.isEmpty() || !readOnly(transactional.get())) continue;
        checked++;
        if (!"REPEATABLE_READ".equals(isolation(transactional.get())))
          violations.add(path.getFileName().toString());
      }
    }
    assertTrue(checked > 10, "Only " + checked + " read-only transactions were checked");
    assertTrue(violations.isEmpty(), () -> String.join("\n", violations));
  }

  private static boolean readOnly(Annotation transactional) {
    return transactional.elements().stream()
        .anyMatch(element ->
            element.name().equalsString("readOnly")
                && element.value() instanceof AnnotationValue.OfBoolean flag
                && flag.booleanValue());
  }

  private static String isolation(Annotation transactional) {
    return transactional.elements().stream()
        .filter(element -> element.name().equalsString("isolation"))
        .map(element -> ((AnnotationValue.OfEnum) element.value()).constantName().stringValue())
        .findFirst()
        .orElse("DEFAULT");
  }

  static List<Path> applicationClasses() throws Exception {
    return classes("gamma.application.classes", "it/chalmers/gamma/app");
  }

  private static List<Path> classes(String property, String packages) throws Exception {
    var classes = new ArrayList<Path>();
    for (String directory : System.getProperty(property).split(java.io.File.pathSeparator)) {
      var root = Path.of(directory, packages);
      try (var files = Files.walk(root)) {
        var found = files.filter(path -> path.toString().endsWith(".class")).toList();
        assertTrue(!found.isEmpty(), directory);
        classes.addAll(found);
      }
    }
    return classes;
  }
}
