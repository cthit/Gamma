package it.chalmers.gamma.security;

import it.chalmers.gamma.adapter.primary.rpc.RpcDispatcher;
import it.chalmers.gamma.adapter.primary.rpc.RpcOriginFilter;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@EnableWebMvc
public class MvcConfig implements WebMvcConfigurer {

  /** Turns away calls of the web interface's API that don't come from Gamma's own pages. */
  @Bean
  public FilterRegistrationBean<RpcOriginFilter> rpcOriginFilter(
      @Value("${application.base-url}") String baseUrl) {
    FilterRegistrationBean<RpcOriginFilter> registration =
        new FilterRegistrationBean<>(new RpcOriginFilter(baseUrl));
    registration.setUrlPatterns(List.of(RpcDispatcher.PATH + "*"));
    // Before the security filters, so that nothing else sees a call from somewhere else.
    registration.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER - 10);
    return registration;
  }

  @Override
  public void addResourceHandlers(ResourceHandlerRegistry registry) {
    // Static files are looked up before any controller, so that the web interface's page
    // (SpaController, mapped to every path) never answers a request for one of them.
    registry.setOrder(-1);

    // The scripts, styles and fonts of the web interface. Vite puts a hash of the content in
    // their names, so they never change and browsers may keep them.
    registry
        .addResourceHandler("/assets/**")
        .addResourceLocations("classpath:/web/assets/")
        .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());

    registry
        .addResourceHandler("/img/**")
        .addResourceLocations("classpath:/web/img/")
        .setCacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePublic());

    registry.addResourceHandler("/robots.txt").addResourceLocations("classpath:/web/");
  }
}
