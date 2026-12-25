package it.chalmers.gamma.platform.rpc;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.aop.support.AopUtils;
import org.springframework.stereotype.Component;

/** Every method that the web can call, by {@code service/method}. */
@Component
public final class RpcMethods {

  record Callable(RpcMethod<?, ?> method, Who who) {}

  private final Map<String, Callable> methods = new HashMap<>();

  RpcMethods(List<RpcService> services) {
    var mistakes = new ArrayList<String>();
    for (RpcService service : services) {
      Class<?> type = AopUtils.getTargetClass(service);
      RpcServiceDefinition definition = service.rpcDefinition();
      for (RpcMethod<?, ?> method : definition.methods()) {
        String name = definition.name() + "/" + method.name();
        Allow allow = allow(type, method);
        if (allow == null) {
          mistakes.add(
              type.getSimpleName() + " does not say who may call " + name + ": add @Allow");
        } else if (this.methods.put(name, new Callable(method, allow.value())) != null) {
          mistakes.add(name + " is implemented more than once");
        }
      }
    }
    for (String service : RpcServices.NAMES) {
      if (this.methods.keySet().stream().noneMatch(name -> name.startsWith(service + "/"))) {
        mistakes.add(service + " is in proto but no class implements it");
      }
    }
    if (!mistakes.isEmpty()) throw new IllegalStateException(String.join("\n", mistakes));
  }

  private static Allow allow(Class<?> type, RpcMethod<?, ?> rpc) {
    String name = Character.toLowerCase(rpc.name().charAt(0)) + rpc.name().substring(1);
    Class<?> request = rpc.requestPrototype().getClass();
    return Arrays.stream(type.getMethods())
        .filter(method -> method.getName().equals(name) && !method.isBridge())
        .filter(method -> Arrays.equals(method.getParameterTypes(), new Class<?>[] {request}))
        .findFirst()
        .map((Method method) -> method.getAnnotation(Allow.class))
        .orElseGet(() -> type.getAnnotation(Allow.class));
  }

  Optional<Callable> find(String name) {
    return Optional.ofNullable(this.methods.get(name));
  }

  /** Who may call the method at this path below {@code /rpc/}, if there is such a method. */
  public Optional<Who> whoMayCall(String name) {
    return find(name).map(Callable::who);
  }
}
