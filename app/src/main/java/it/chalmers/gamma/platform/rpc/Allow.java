package it.chalmers.gamma.platform.rpc;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Who may call this method, or every method of the class that does not say otherwise.
 *
 * <p>Gamma does not start if a method has none. Rules that depend on the data, such as "the owner
 * of the client", belong in the method itself.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface Allow {
  Who value();
}
