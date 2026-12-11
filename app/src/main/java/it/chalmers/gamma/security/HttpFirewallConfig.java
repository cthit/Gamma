package it.chalmers.gamma.security;

import it.chalmers.gamma.app.validation.StorableText;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.firewall.HttpFirewall;
import org.springframework.security.web.firewall.StrictHttpFirewall;

@Configuration
public class HttpFirewallConfig {

  /**
   * Spring Security's default firewall, which also turns away a request with a parameter that
   * PostgreSQL can't store, such as a NUL character in the username of a sign-in: as a bad request,
   * before anything looks it up. Calls of the web interface send no parameters; RpcDispatcher
   * checks the text of their messages.
   */
  @Bean
  public HttpFirewall httpFirewall() {
    StrictHttpFirewall firewall = new StrictHttpFirewall();
    firewall.setAllowedParameterValues(StorableText::isStorable);
    return firewall;
  }
}
