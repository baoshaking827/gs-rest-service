package com.example.restservice;

import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import javax.crypto.KeyGenerator;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class LoginTokens {
  static final String COOKIE = "READER_LOGIN";
  static final Duration LIFETIME = Duration.ofHours(2);
  private static final String ISSUER = "urn:local:paper-reader";
  private final JwtEncoder encoder;
  private final JwtDecoder decoder;
  private final JdbcTemplate jdbc;

  LoginTokens(JdbcTemplate jdbc) throws NoSuchAlgorithmException {
    this.jdbc = jdbc;
    // This is a single local process. Restarting it intentionally ends all browser logins.
    var generator = KeyGenerator.getInstance("HmacSHA256");
    generator.init(256);
    var key = generator.generateKey();
    encoder = NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
    var verifier = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    var standard = JwtValidators.createDefaultWithIssuer(ISSUER);
    verifier.setJwtValidator(jwt -> {
      var result = standard.validate(jwt);
      if (result.hasErrors()) return result;
      if (jwt.getExpiresAt() != null && jwt.getExpiresAt().isAfter(Instant.now())
          && jdbc.queryForObject("""
              SELECT COUNT(*) FROM account_login WHERE id = ? AND owner_id = ? AND expires_at > ?
              """, Integer.class, jwt.getId(), jwt.getSubject(), System.currentTimeMillis()) == 1) {
        return OAuth2TokenValidatorResult.success();
      }
      return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
    });
    decoder = verifier;
  }

  JwtDecoder decoder() {
    return decoder;
  }

  @Transactional
  public String issue(AccountService.Account account) {
    var now = Instant.now();
    var expiry = now.plus(LIFETIME);
    var id = UUID.randomUUID().toString();
    var claims = JwtClaimsSet.builder().issuer(ISSUER).subject(account.id()).id(id)
        .claim("username", account.username()).issuedAt(now).expiresAt(expiry).build();
    var header = JwsHeader.with(MacAlgorithm.HS256).build();
    String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    jdbc.update("DELETE FROM account_login WHERE expires_at <= ?", now.toEpochMilli());
    jdbc.update("INSERT INTO account_login (id, owner_id, expires_at) VALUES (?, ?, ?)",
        id, account.id(), expiry.toEpochMilli());
    return token;
  }

  void revoke(Jwt jwt) {
    jdbc.update("DELETE FROM account_login WHERE id = ? AND owner_id = ?", jwt.getId(), jwt.getSubject());
  }
}
