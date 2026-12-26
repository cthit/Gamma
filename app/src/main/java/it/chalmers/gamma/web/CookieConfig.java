package it.chalmers.gamma.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;

/** The cookie of the session. It is only sent over HTTPS, and scripts can't read it. */
@Configuration
class CookieConfig {

  static final String SESSION_COOKIE = "gamma";

  @Bean
  CookieSerializer cookieSerializer(
      @Value("${application.cookie.validity-time}") int validityInSeconds) {
    var cookie = new DefaultCookieSerializer();
    cookie.setCookieName(SESSION_COOKIE);
    cookie.setCookiePath("/");
    cookie.setCookieMaxAge(validityInSeconds);
    cookie.setSameSite("LAX");
    cookie.setUseSecureCookie(true);
    cookie.setUseHttpOnlyCookie(true);
    return cookie;
  }
}
