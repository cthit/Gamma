package it.chalmers.gamma.adapter.primary.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import it.chalmers.gamma.app.validation.SuccessfulValidation;
import it.chalmers.gamma.app.validation.ValidationHelper;
import org.junit.jupiter.api.Test;
import org.springframework.web.util.HtmlUtils;

class HtmlValidationCompatibilityTest {
  @Test
  void plainJavaValidationKeepsTheSpringUtf8EscapingRules() {
    for (int code = Character.MIN_VALUE; code <= Character.MAX_VALUE; code++) {
      String value = String.valueOf((char) code);
      assertEquals(
          value.equals(HtmlUtils.htmlEscape(value, "UTF-8")),
          ValidationHelper.SANITIZED_HTML.validate(value) instanceof SuccessfulValidation,
          value);
    }
  }
}
