package it.chalmers.gamma.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.GammaApplication;
import it.chalmers.gamma.adapter.primary.spa.SpaShell;
import it.chalmers.gamma.app.apikey.ApiKeyFacade;
import it.chalmers.gamma.bootstrap.BootstrapAuthenticated;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Every answer that is the web interface's page carries its Content Security Policy and the other
 * headers of a document, whichever security filter chain took the request, also when it is an error
 * page, and also when no chain took it at all. Runs the whole of Gamma, in its servlet container,
 * as only that dispatches errors to the error page like in production. Needs Docker, for PostgreSQL
 * and Redis.
 */
class EveryPageCarriesItsPolicyTest {

  private static ConfigurableApplicationContext gamma;
  private static String base;
  private static final HttpClient CLIENT =
      HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

  @BeforeAll
  static void start() throws IOException {
    Path uploads = Files.createTempDirectory("gamma-uploads");
    gamma =
        new SpringApplicationBuilder(GammaApplication.class)
            // Not the configurations of other tests, which component scanning would find.
            .initializers(context ->
                context.getBeanFactory().registerSingleton("withoutTests", new WithoutTests()))
            .run(
                "--server.port=0",
                "--application.production=false",
                "--gamma.dev-services.enabled=true",
                "--application.files.path=" + uploads + "/",
                "--spring.main.banner-mode=off");
    int port = ((WebServerApplicationContext) gamma).getWebServer().getPort();
    base = "http://localhost:" + port;
  }

  private static final class WithoutTests extends TypeExcludeFilter {
    @Override
    public boolean match(MetadataReader reader, MetadataReaderFactory factory) {
      String name = reader.getClassMetadata().getClassName();
      return name.endsWith("Test") || name.contains("Test$");
    }
  }

  @AfterAll
  static void stop() {
    if (gamma != null) {
      gamma.close();
    }
  }

  @Test
  void aPageOfTheWebChain() throws Exception {
    assertPage(get("/login"), 200);
    assertPage(get("/privacy"), 200);
  }

  @Test
  void anErrorPageOfTheWebChain() throws Exception {
    assertPage(get("/assets/index-gone.js"), 404);
    assertPage(get("/img/gone.svg"), 404);
  }

  /** The images chain takes only the images, and nothing it takes is a page. */
  @Test
  void pathsThatOnlyLookLikeImagesAreCheckedAsPages() throws Exception {
    for (String path :
        List.of("/images?x", "/images?x=1", "/imagesfoo", "/images", "/images/", "/images/?x")) {
      HttpResponse<String> response = get(path);
      assertNoPageWithoutPolicy(response);
      // Not signed in, so these go to signing in like any page, and are no page of their own.
      assertEquals(302, response.statusCode(), path);
      assertEquals(Optional.of("/login"), response.headers().firstValue("Location"), path);
    }
  }

  @Test
  void anErrorPageOfTheImagesChain() throws Exception {
    assertPage(get("/images/nope"), 404);
    assertPage(get("/images/user/avatar/not-a-uuid"), 400);
  }

  @Test
  void anErrorPageOfTheAuthorizationServerChain() throws Exception {
    assertPage(get("/oauth2/authorize?response_type=code&client_id=nope&scope=openid"), 400);
  }

  @Test
  void anErrorPageOfTheApiChain() throws Exception {
    ApiKeyFacade.CreatedApiKey key;
    SecurityContextHolder.getContext().setAuthentication(new BootstrapAuthenticated());
    try {
      key =
          gamma
              .getBean(ApiKeyFacade.class)
              .create(new ApiKeyFacade.NewApiKey("policy-test", "", "", "INFO"));
    } finally {
      SecurityContextHolder.clearContext();
    }
    Map<String, String> signedIn =
        Map.of("Authorization", "pre-shared " + key.apiKey().id() + ":" + key.token());

    assertPage(get("/api/info/v1/nope", signedIn), 404);
  }

  /** Turned away by the firewall, before any chain. */
  @Test
  void anErrorPageOfNoChain() throws Exception {
    assertPage(get("/login;jsessionid=x"), 400);
    assertPage(get("/login/%2e%2e/privacy"), 400);
  }

  private static void assertPage(HttpResponse<String> response, int status) {
    String path = response.request().uri().toString();
    assertEquals(status, response.statusCode(), path);
    assertEquals(Optional.of("page"), response.headers().firstValue(SpaShell.SHELL_HEADER), path);
    assertNoPageWithoutPolicy(response);
  }

  /** Anything that is HTML, or the page, carries the policy, once and exactly. */
  private static void assertNoPageWithoutPolicy(HttpResponse<String> response) {
    String path = response.request().uri().toString();
    boolean html =
        response.headers().firstValue("Content-Type").orElse("").startsWith("text/html")
            || response.headers().firstValue(SpaShell.SHELL_HEADER).isPresent();
    if (!html) {
      assertTrue(response.body().isEmpty(), path + " answered something that is not a page");
      return;
    }
    assertEquals(
        List.of(SpaShell.CONTENT_SECURITY_POLICY),
        response.headers().allValues("Content-Security-Policy"),
        path);
    assertEquals(List.of("nosniff"), response.headers().allValues("X-Content-Type-Options"), path);
    assertEquals(List.of("DENY"), response.headers().allValues("X-Frame-Options"), path);
    assertEquals(List.of("no-store"), response.headers().allValues("Cache-Control"), path);
  }

  private static HttpResponse<String> get(String path) throws Exception {
    return get(path, Map.of());
  }

  private static HttpResponse<String> get(String path, Map<String, String> headers)
      throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create(base + path))
            .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8");
    headers.forEach(request::header);
    return CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }
}
