package it.chalmers.gamma.platform;

public sealed interface ValidationResult permits FailedValidation, SuccessfulValidation {}
