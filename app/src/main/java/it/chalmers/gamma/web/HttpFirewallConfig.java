package it.chalmers.gamma.web;

import it.chalmers.gamma.platform.StorableText;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.firewall.HttpFirewall;
import org.springframework.security.web.firewall.StrictHttpFirewall;

/** Refuses requests with text that the database could not store, before anyone reads them. */
@Configuration
class HttpFirewallConfig {

  @Bean
  HttpFirewall httpFirewall() {
    var firewall = new StrictHttpFirewall();
    firewall.setAllowedParameterValues(StorableText::isStorable);
    return firewall;
  }
}
