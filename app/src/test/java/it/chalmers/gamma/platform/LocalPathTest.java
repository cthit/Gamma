package it.chalmers.gamma.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class LocalPathTest {

  @Test
  void pathsOfGammaAreSamePaths() {
    for (String path :
        List.of(
            "/",
            "/login?error",
            "/me/security#passkeys",
            "/users/1?q=//evil.example",
            "/a//b",
            "/me/../users",
            "/./me",
            "/..")) {
      assertTrue(LocalPath.is(path), path);
    }
  }

  @Test
  void anotherSiteIsNot() {
    for (String path :
        List.of("https://evil.example/", "//evil.example", "/\\evil.example", "/me\tx", "me", "")) {
      assertFalse(LocalPath.is(path), path);
    }
    assertFalse(LocalPath.is(null));
  }

  @Test
  void aPathThatTheBrowserMakesProtocolRelativeIsNot() {
    for (String path :
        List.of(
            "/.//evil.example",
            "/.//evil.example/x?y#z",
            "/..//evil.example",
            "/%2e//evil.example",
            "/%2E%2e//evil.example",
            "/me/..//evil.example",
            "/me/%2e%2e//evil.example",
            "/a/b/../..//evil.example",
            "/././/evil.example")) {
      assertFalse(LocalPath.is(path), path);
    }
  }

  @Test
  void dotSegmentsAreRemovedLikeTheBrowserRemovesThem() {
    assertEquals("/users", LocalPath.resolvedPath("/me/../users?x=/../.."));
    assertEquals("/me/", LocalPath.resolvedPath("/me/."));
    assertEquals("/", LocalPath.resolvedPath("/me/.."));
    assertEquals("//evil.example", LocalPath.resolvedPath("/.//evil.example#x"));
    assertEquals("/a//b", LocalPath.resolvedPath("/a//b"));
  }
}
