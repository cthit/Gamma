package it.chalmers.gamma.platform;

public interface Validator<T> {
  ValidationResult validate(T value);
}
