package com.example.restservice;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class AccountService {
  record Account(String id, String username) {}
  private record Stored(Account account, String hash) {}
  private static final Pattern NAME = Pattern.compile("[a-zA-Z0-9_]{3,32}");

  private final JdbcTemplate jdbc;
  private final PasswordEncoder encoder;
  private final String dummyHash;

  AccountService(JdbcTemplate jdbc, PasswordEncoder encoder) {
    this.jdbc = jdbc;
    this.encoder = encoder;
    this.dummyHash = encoder.encode(UUID.randomUUID().toString());
  }

  Account register(String username, String password) {
    String name = normalize(username);
    if (name.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "用户名需为 3 至 32 位英文字母、数字或下划线。");
    }
    if (!validPassword(password)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "密码至少 15 个字符，最多 72 个 UTF-8 字节，不能全为空格。");
    }
    var account = new Account(UUID.randomUUID().toString(), name);
    try {
      jdbc.update("INSERT INTO app_user (id, username, password_hash, created_at) VALUES (?, ?, ?, ?)",
          account.id(), name, encoder.encode(password), System.currentTimeMillis());
    } catch (DuplicateKeyException duplicate) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "用户名已存在，换一个名字或直接登录。");
    }
    return account;
  }

  Account authenticate(String username, String password) {
    var user = jdbc.query("SELECT id, username, password_hash FROM app_user WHERE username = ?",
        (rs, i) -> new Stored(new Account(rs.getString(1), rs.getString(2)), rs.getString(3)),
        normalize(username)).stream().findFirst();
    // Check a real hash even for an unknown name. Never trim or truncate a password.
    if (!validPassword(password) || !encoder.matches(password, user.map(Stored::hash).orElse(dummyHash))
        || user.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "用户名或密码不正确。");
    }
    return user.get().account();
  }

  private static String normalize(String username) {
    String name = username == null ? "" : username.strip();
    return NAME.matcher(name).matches() ? name.toLowerCase(Locale.ROOT) : "";
  }

  private static boolean validPassword(String password) {
    return password != null && password.length() <= 72 && !password.isBlank()
        && password.codePointCount(0, password.length()) >= 15 && password.indexOf('\0') < 0
        && StandardCharsets.UTF_8.newEncoder().canEncode(password)
        && password.getBytes(StandardCharsets.UTF_8).length <= 72;
  }
}
