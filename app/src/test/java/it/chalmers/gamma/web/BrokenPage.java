package it.chalmers.gamma.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class BrokenPage {

  static final String PATH = "/test/broken-page";

  @GetMapping(PATH)
  String fail() {
    throw new IllegalStateException("Test failure <example>");
  }
}
