package it.chalmers.gamma.testing;

import java.net.http.HttpHeaders;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** What Gamma answered to a request that is not an RPC. */
public record Page(int status, HttpHeaders headers, byte[] bytes) {

  public String body() {
    return new String(this.bytes, StandardCharsets.UTF_8);
  }

  /** Where the answer redirects to, or null. */
  public String location() {
    return header("Location");
  }

  /** Like {@link #location}, but without the host when that is Gamma. */
  public String path() {
    return location() == null ? null : location().replaceFirst("^https?://localhost(:\\d+)?", "");
  }

  public String header(String name) {
    return this.headers.firstValue(name).orElse(null);
  }

  public List<String> headers(String name) {
    return this.headers.allValues(name);
  }

  @Override
  public String toString() {
    return this.status + " " + this.headers.map() + " " + body();
  }
}
