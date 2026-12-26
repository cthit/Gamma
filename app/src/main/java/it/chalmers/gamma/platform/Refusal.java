package it.chalmers.gamma.platform;

import java.util.Arrays;
import java.util.List;

public final class Refusal extends RuntimeException {

  public enum Kind {
    INVALID,
    NOT_FOUND,
    DENIED,
    NOT_POSSIBLE,
    CHANGED
  }

  public record Field(String name, String problem) {}

  private final Kind kind;
  private final List<Field> fields;

  private Refusal(Kind kind, String message) {
    this(kind, message, List.of());
  }

  private Refusal(Kind kind, String message, List<Field> fields) {
    super(message);
    this.kind = kind;
    this.fields = fields;
  }

  public static Refusal field(String name, String problem) {
    return fields(List.of(new Field(name, problem)));
  }

  static Refusal fields(List<Field> fields) {
    String message = fields.size() == 1 ? fields.getFirst().problem() : "Some fields are not valid";
    return new Refusal(Kind.INVALID, message, List.copyOf(fields));
  }

  public static Refusal notFound(String message) {
    return new Refusal(Kind.NOT_FOUND, message);
  }

  public static Refusal denied() {
    return denied("You are not authorized to view this page.");
  }

  public static Refusal denied(String message) {
    return new Refusal(Kind.DENIED, message);
  }

  public static Refusal notPossible(String message) {
    return new Refusal(Kind.NOT_POSSIBLE, message);
  }

  public static Refusal changed() {
    return changed(
        "This item was modified by someone else while you were editing it. Reload the page to"
            + " get the latest version, then apply your changes again.");
  }

  public static Refusal changed(String message) {
    return new Refusal(Kind.CHANGED, message);
  }

  public Kind kind() {
    return this.kind;
  }

  public List<Field> fields() {
    return this.fields;
  }

  public String where() {
    return Arrays.stream(getStackTrace())
        .filter(line -> !line.getClassName().equals(Refusal.class.getName()))
        .filter(line -> !line.getClassName().equals(FieldErrors.class.getName()))
        .findFirst()
        .map(StackTraceElement::toString)
        .orElse("an unknown line");
  }
}
