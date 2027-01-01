package com.example.restservice;

import java.time.Duration;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/auth")
class AuthController {
  record Profile(String username) {}
  private final AccountService accounts;
  private final LoginTokens tokens;
  private final CookieCsrfTokenRepository csrf;

  AuthController(AccountService accounts, LoginTokens tokens, CookieCsrfTokenRepository csrf) {
    this.accounts = accounts;
    this.tokens = tokens;
    this.csrf = csrf;
  }

  @GetMapping("/csrf")
  Map<String, String> csrf(CsrfToken token) {
    return Map.of("token", token.getToken());
  }

  @PostMapping("/register")
  @ResponseStatus(HttpStatus.CREATED)
  @Transactional
  public Profile register(@RequestBody JsonNode body, HttpServletRequest request, HttpServletResponse response) {
    var account = accounts.register(body.path("username").stringValue(null), body.path("password").stringValue(null));
    return signIn(account, request, response);
  }

  @PostMapping("/login")
  Profile login(@RequestBody JsonNode body, HttpServletRequest request, HttpServletResponse response) {
    var account = accounts.authenticate(body.path("username").stringValue(null), body.path("password").stringValue(null));
    return signIn(account, request, response);
  }

  @GetMapping("/me")
  Profile me(@AuthenticationPrincipal Jwt jwt) {
    return new Profile(jwt.getClaimAsString("username"));
  }

  @PostMapping("/logout")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void logout(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request, HttpServletResponse response) {
    tokens.revoke(jwt);
    changeLogin("", Duration.ZERO, request, response);
  }

  private Profile signIn(AccountService.Account account, HttpServletRequest request, HttpServletResponse response) {
    changeLogin(tokens.issue(account), LoginTokens.LIFETIME, request, response);
    return new Profile(account.username());
  }

  private void changeLogin(String value, Duration age, HttpServletRequest request, HttpServletResponse response) {
    var cookie = ResponseCookie.from(LoginTokens.COOKIE, value)
        .path("/api").sameSite("Strict").httpOnly(true).secure(request.isSecure()).maxAge(age).build();
    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    csrf.saveToken(null, request, response);
  }

  @ExceptionHandler(ResponseStatusException.class)
  ResponseEntity<Map<String, String>> error(ResponseStatusException e) {
    return ResponseEntity.status(e.getStatusCode()).body(Map.of("message", e.getReason()));
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  Map<String, String> malformed() {
    return Map.of("message", "请检查用户名和密码格式。");
  }
}
