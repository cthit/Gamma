package it.chalmers.gamma.adapter.primary.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class PageRedirectsSupportTest {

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
      assertTrue(PageRedirectsSupport.isSamePath(path), path);
    }
  }

  @Test
  void anotherSiteIsNot() {
    for (String path :
        List.of("https://evil.example/", "//evil.example", "/\\evil.example", "/me\tx", "me", "")) {
      assertFalse(PageRedirectsSupport.isSamePath(path), path);
    }
    assertFalse(PageRedirectsSupport.isSamePath(null));
  }

  /** The browser removes their dot segments, which leaves //evil.example: another site's url. */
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
      assertFalse(PageRedirectsSupport.isSamePath(path), path);
    }
  }

  @Test
  void dotSegmentsAreRemovedLikeTheBrowserRemovesThem() {
    assertEquals("/users", PageRedirectsSupport.resolvedPath("/me/../users?x=/../.."));
    assertEquals("/me/", PageRedirectsSupport.resolvedPath("/me/."));
    assertEquals("/", PageRedirectsSupport.resolvedPath("/me/.."));
    assertEquals("//evil.example", PageRedirectsSupport.resolvedPath("/.//evil.example#x"));
    assertEquals("/a//b", PageRedirectsSupport.resolvedPath("/a//b"));
  }
}
