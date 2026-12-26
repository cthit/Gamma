package it.chalmers.gamma.web;

import it.chalmers.gamma.platform.rpc.RpcOriginFilter;
import it.chalmers.gamma.platform.rpc.RpcPath;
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
class MvcConfig implements WebMvcConfigurer {
  private static final int BEFORE_SPRING_SECURITY =
      SecurityFilterProperties.DEFAULT_FILTER_ORDER - 10;
  private static final int BEFORE_SPA_FALLBACK = -1;

  @Bean
  FilterRegistrationBean<RpcOriginFilter> rpcOriginFilter(
      @Value("${application.base-url}") String baseUrl) {
    var registration = new FilterRegistrationBean<>(new RpcOriginFilter(baseUrl));
    registration.setUrlPatterns(List.of(RpcPath.PREFIX + "*"));
    registration.setOrder(BEFORE_SPRING_SECURITY);
    return registration;
  }

  @Override
  public void addResourceHandlers(ResourceHandlerRegistry registry) {
    registry.setOrder(BEFORE_SPA_FALLBACK);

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
