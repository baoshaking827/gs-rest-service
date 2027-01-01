package com.example.restservice;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.util.WebUtils;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {
  private static final String CSRF = "/api/auth/csrf";
  private static final String REGISTER = "/api/auth/register";
  private static final String LOGIN = "/api/auth/login";

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder(11);
  }

  @Bean
  CookieCsrfTokenRepository csrfRepository() {
    var repository = new CookieCsrfTokenRepository();
    repository.setCookieName("READER_CSRF");
    repository.setHeaderName("X-CSRF-TOKEN");
    repository.setCookieCustomizer(c -> c.path("/api").httpOnly(true).sameSite("Strict"));
    return repository;
  }

  @Bean
  SecurityFilterChain security(HttpSecurity http, LoginTokens tokens,
                               CookieCsrfTokenRepository csrf) throws Exception {
    // Keep the CSRF filter active for every write, including cookie-authenticated uploads.
    AuthenticationManager manager = new ProviderManager(new JwtAuthenticationProvider(tokens.decoder()));
    var filter = new BearerTokenAuthenticationFilter(manager, SecurityConfig::fromCookie);
    filter.setAuthenticationEntryPoint((req, res, error) -> res.setStatus(HttpServletResponse.SC_UNAUTHORIZED));
    return http
        .sessionManagement(s -> s.disable())
        .securityContext(c -> c.securityContextRepository(new NullSecurityContextRepository()))
        .requestCache(c -> c.disable())
        .logout(l -> l.disable())
        .csrf(c -> c.csrfTokenRepository(csrf))
        .addFilterBefore(filter, AnonymousAuthenticationFilter.class)
        .authorizeHttpRequests(a -> a
            .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
            .requestMatchers(CSRF, REGISTER, LOGIN, "/greeting", "/", "/index.html", "/papers.html",
                "/login.html", "/*.css", "/*.js", "/favicon.ico").permitAll()
            .anyRequest().authenticated())
        .exceptionHandling(e -> e.authenticationEntryPoint(
            (req, res, error) -> res.setStatus(HttpServletResponse.SC_UNAUTHORIZED)))
        .build();
  }

  private static Authentication fromCookie(HttpServletRequest request) {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    // A stale cookie must not prevent signing in again or obtaining a fresh CSRF token.
    if (!path.startsWith("/api/") || CSRF.equals(path) || LOGIN.equals(path) || REGISTER.equals(path)) {
      return null;
    }
    var cookie = WebUtils.getCookie(request, LoginTokens.COOKIE);
    return cookie == null || cookie.getValue().isBlank()
        ? null : new BearerTokenAuthenticationToken(cookie.getValue());
  }
}
