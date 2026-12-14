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

  @Bean
  public FilterRegistrationBean<RpcOriginFilter> rpcOriginFilter(
      @Value("${application.base-url}") String baseUrl) {
    FilterRegistrationBean<RpcOriginFilter> registration =
        new FilterRegistrationBean<>(new RpcOriginFilter(baseUrl));
    registration.setUrlPatterns(List.of(RpcDispatcher.PATH + "*"));
    registration.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER - 10);
    return registration;
  }

  @Override
  public void addResourceHandlers(ResourceHandlerRegistry registry) {
    registry.setOrder(-1);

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
