package it.chalmers.gamma.platform;

import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Collects what is wrong in a form, so that every problem is shown at once. */
public final class FieldErrors {

  private final List<Refusal.Field> fields = new ArrayList<>();

  public FieldErrors check(String field, Rule rule, @Nullable String value) {
    String problem = rule.problemWith(value);
    return problem == null ? this : add(field, problem);
  }

  public FieldErrors add(String field, String problem) {
    this.fields.add(new Refusal.Field(field, problem));
    return this;
  }

  public boolean isEmpty() {
    return this.fields.isEmpty();
  }

  public void throwIfAny() {
    if (!this.fields.isEmpty()) throw Refusal.fields(this.fields);
  }
}
