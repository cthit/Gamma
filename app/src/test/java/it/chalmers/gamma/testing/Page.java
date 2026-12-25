package it.chalmers.gamma.testing;

import java.net.http.HttpHeaders;

/** What Gamma answered to a request that is not an RPC. */
public record Page(int status, HttpHeaders headers, String body) {

  /** Where the answer redirects to, or null. */
  public String location() {
    return header("Location");
  }

  public String header(String name) {
    return this.headers.firstValue(name).orElse(null);
  }
}
