package it.chalmers.gamma.codegen;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorSet;
import com.google.protobuf.DescriptorProtos.MethodDescriptorProto;
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/**
 * Writes one Java interface for each service in {@code proto/}, which the class that answers its
 * calls implements. The verb a method begins with decides whether it only reads.
 */
public abstract class GenerateRpcServices extends DefaultTask {

  private static final String RUNTIME = "it.chalmers.gamma.platform.rpc";

  private static final Set<String> QUERIES = Set.of("Get", "List", "Suggest");

  private static final Set<String> COMMANDS =
      Set.of(
          "Activate", "Add", "Allow", "Cancel", "Change", "Clear", "Confirm", "Create", "Delete",
          "Disable", "Dismiss", "Enable", "Finish", "Prepare", "Remove", "Replace", "Request",
          "Resend", "Reset", "Retract", "Review", "Set", "Start", "Update");

  @InputFile
  @PathSensitive(PathSensitivity.NONE)
  public abstract RegularFileProperty getDescriptorSet();

  @OutputDirectory
  public abstract DirectoryProperty getOutputDirectory();

  @TaskAction
  public void generate() throws IOException {
    FileDescriptorSet set;
    try (InputStream in = Files.newInputStream(getDescriptorSet().get().getAsFile().toPath())) {
      set = FileDescriptorSet.parseFrom(in);
    }

    Map<String, String> javaTypes = new HashMap<>();
    for (FileDescriptorProto file : set.getFileList()) {
      for (DescriptorProto message : file.getMessageTypeList()) {
        javaTypes.put("." + qualified(file.getPackage(), message.getName()), javaType(file, message));
      }
    }

    Path out = getOutputDirectory().get().getAsFile().toPath();
    deleteRecursively(out);
    Files.createDirectories(out);

    List<String> names = new ArrayList<>();
    for (FileDescriptorProto file : set.getFileList()) {
      if (file.getServiceCount() == 0 || file.getPackage().startsWith("google.")) {
        continue;
      }
      String javaPackage = file.getOptions().getJavaPackage();
      if (javaPackage.isEmpty() || !file.getOptions().getJavaMultipleFiles()) {
        throw new GradleException(
            file.getName() + " must set java_package and java_multiple_files = true");
      }
      for (ServiceDescriptorProto service : file.getServiceList()) {
        names.add('"' + qualified(file.getPackage(), service.getName()) + '"');
        String source = serviceInterface(file, javaPackage, service, javaTypes);
        Path dir = out.resolve(javaPackage.replace('.', '/'));
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(service.getName() + "Rpc.java"), source);
      }
    }
    writeServiceNames(out, names);
  }

  private static void writeServiceNames(Path out, List<String> names) throws IOException {
    Path dir = out.resolve(RUNTIME.replace('.', '/'));
    Files.createDirectories(dir);
    Files.writeString(
        dir.resolve("RpcServices.java"),
        """
        package %s;

        /** The services in proto. */
        final class RpcServices {
          static final java.util.List<String> NAMES =
              java.util.List.of(
                  %s);

          private RpcServices() {}
        }
        """
            .formatted(RUNTIME, String.join(",\n          ", names)));
  }

  private static String serviceInterface(
      FileDescriptorProto file,
      String javaPackage,
      ServiceDescriptorProto service,
      Map<String, String> javaTypes) {
    String fullName = qualified(file.getPackage(), service.getName());
    String name = service.getName() + "Rpc";

    StringBuilder methods = new StringBuilder();
    StringBuilder definitions = new StringBuilder();
    for (MethodDescriptorProto method : service.getMethodList()) {
      if (method.getClientStreaming() || method.getServerStreaming()) {
        throw new GradleException(fullName + "/" + method.getName() + " must be unary");
      }
      String input = resolve(javaTypes, method.getInputType(), fullName, method);
      String output = resolve(javaTypes, method.getOutputType(), fullName, method);
      String javaMethod = lowerCamel(method.getName());

      methods
          .append("\n  /** {@code ")
          .append(fullName)
          .append('/')
          .append(method.getName())
          .append("} */\n  ")
          .append(output)
          .append(' ')
          .append(javaMethod)
          .append('(')
          .append(input)
          .append(" request);\n");

      if (!definitions.isEmpty()) {
        definitions.append(",\n");
      }
      definitions
          .append("            ")
          .append(RUNTIME)
          .append(".RpcMethod.")
          .append(kind(fullName, method.getName()))
          .append("(\"")
          .append(method.getName())
          .append("\", ")
          .append(input)
          .append(".getDefaultInstance(), this::")
          .append(javaMethod)
          .append(')');
    }

    return """
        package %s;

        @javax.annotation.processing.Generated("it.chalmers.gamma.codegen.GenerateRpcServices")
        public interface %s extends %s.RpcService {

          String SERVICE_NAME = "%s";
        %s
          @Override
          default %s.RpcServiceDefinition rpcDefinition() {
            return new %s.RpcServiceDefinition(
                SERVICE_NAME,
                java.util.List.of(
        %s));
          }
        }
        """
        .formatted(
            javaPackage,
            name,
            RUNTIME,
            fullName,
            methods,
            RUNTIME,
            RUNTIME,
            definitions);
  }

  private static String kind(String service, String method) {
    int end = 1;
    while (end < method.length() && Character.isLowerCase(method.charAt(end))) end++;
    String verb = method.substring(0, end);
    if (QUERIES.contains(verb)) return "query";
    if (COMMANDS.contains(verb)) return "command";
    throw new GradleException(
        service
            + "/"
            + method
            + " starts with a verb that is listed neither as a query nor as a command");
  }

  private static String resolve(
      Map<String, String> javaTypes, String type, String service, MethodDescriptorProto method) {
    String javaType = javaTypes.get(type);
    if (javaType == null) {
      throw new GradleException(
          service
              + "/"
              + method.getName()
              + " uses "
              + type
              + ", which must be a top level message");
    }
    return javaType;
  }

  private static String javaType(FileDescriptorProto file, DescriptorProto message) {
    String javaPackage =
        file.getOptions().hasJavaPackage()
            ? file.getOptions().getJavaPackage()
            : file.getPackage();
    if (file.getOptions().getJavaMultipleFiles()) {
      return qualified(javaPackage, message.getName());
    }
    String outer =
        file.getOptions().hasJavaOuterClassname()
            ? file.getOptions().getJavaOuterClassname()
            : upperCamel(baseName(file.getName()));
    return qualified(javaPackage, outer + "." + message.getName());
  }

  private static String baseName(String fileName) {
    String name = fileName.substring(fileName.lastIndexOf('/') + 1);
    return name.endsWith(".proto") ? name.substring(0, name.length() - 6) : name;
  }

  private static String upperCamel(String snake) {
    StringBuilder result = new StringBuilder();
    boolean upper = true;
    for (char c : snake.toCharArray()) {
      if (c == '_' || c == '-') {
        upper = true;
      } else {
        result.append(upper ? Character.toUpperCase(c) : c);
        upper = false;
      }
    }
    return result.toString();
  }

  private static String lowerCamel(String name) {
    return Character.toLowerCase(name.charAt(0)) + name.substring(1);
  }

  private static String qualified(String prefix, String name) {
    return prefix.isEmpty() ? name : prefix + "." + name;
  }

  private static void deleteRecursively(Path path) throws IOException {
    if (!Files.exists(path)) {
      return;
    }
    try (var paths = Files.walk(path)) {
      for (Path p : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
        Files.delete(p);
      }
    }
  }
}
