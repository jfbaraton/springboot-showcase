package com.showcase;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;

@Configuration
class SecurityConfig {

  @Bean
  SecurityFilterChain security(
    HttpSecurity http,
    JdbcTemplate db
  ) throws Exception {
    http
      .authorizeHttpRequests(a ->
        a
          .requestMatchers(
            "/",
            "/index.html",
            "/assets/**",
            "/*.js",
            "/*.css",
            "/error",
            "/api/csrf"
          )
          .permitAll()
          .requestMatchers("/api/robots/**")
          .authenticated()
          .requestMatchers("/api/**")
          .authenticated()
          .anyRequest()
          .permitAll()
      )
      .oauth2Login(o -> o.defaultSuccessUrl("/", true))
      .csrf(c -> c.ignoringRequestMatchers("/api/robot/**"))
      .addFilterBefore(
        new OncePerRequestFilter() {
          protected void doFilterInternal(
            HttpServletRequest req,
            HttpServletResponse res,
            FilterChain chain
          ) throws ServletException, IOException {
            String auth = req.getHeader("Authorization");
            if (
              auth != null &&
              auth.startsWith("Bearer ") &&
              req.getRequestURI().startsWith("/api/robot/")
            ) {
              var rows = db.queryForList(
                "SELECT id, can_write FROM robot_account WHERE token_hash = ?",
                Api.hash(auth.substring(7))
              );
              if (!rows.isEmpty()) {
                var row = rows.get(0);
                var roles = List.of(
                  new SimpleGrantedAuthority(
                    Boolean.TRUE.equals(row.get("can_write"))
                      ? "ROBOT_WRITE"
                      : "ROBOT_READ"
                  )
                );
                SecurityContextHolder.getContext().setAuthentication(
                  new UsernamePasswordAuthenticationToken(
                    "robot:" + row.get("id"),
                    null,
                    roles
                  )
                );
              }
            }
            chain.doFilter(req, res);
          }
        },
        UsernamePasswordAuthenticationFilter.class
      );
    return http.build();
  }
}

@RestController
@RequestMapping("/api")
class Api {

  private final JdbcTemplate db;

  Api(JdbcTemplate db) {
    this.db = db;
  }

  static String hash(String token) {
    try {
      return HexFormat.of().formatHex(
        MessageDigest.getInstance("SHA-256").digest(
          token.getBytes(StandardCharsets.UTF_8)
        )
      );
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private long user(OidcUser principal) {
    if (principal == null) throw new ResponseStatusException(
      HttpStatus.FORBIDDEN
    );
    return db.queryForObject(
      "INSERT INTO app_user(google_subject,email) VALUES (?,?) ON CONFLICT (google_subject) DO UPDATE SET email=EXCLUDED.email RETURNING id",
      Long.class,
      principal.getSubject(),
      principal.getEmail()
    );
  }

  @GetMapping("/me")
  Map<String, Object> me(
    @org.springframework.security.core.annotation.AuthenticationPrincipal OidcUser principal
  ) {
    var account = new java.util.HashMap<>(db.queryForMap("SELECT id,email,balance FROM app_user WHERE id=?", user(principal)));
    String name = principal.getFullName();
    account.put("name", name == null || name.isBlank() ? principal.getEmail() : name);
    return account;
  }

  @GetMapping("/robots")
  List<Map<String, Object>> robots(
    @org.springframework.security.core.annotation.AuthenticationPrincipal OidcUser principal
  ) {
    return db.queryForList(
      "SELECT id,name,can_write,balance FROM robot_account WHERE owner_id=? ORDER BY id",
      user(principal)
    );
  }

  @GetMapping("/csrf")
  Map<String, String> csrf(
    org.springframework.security.web.csrf.CsrfToken token
  ) {
    return Map.of("token", token.getToken());
  }

  record NewRobot(String name, boolean canWrite) {}

  @PostMapping("/robots")
  Map<String, Object> create(
    @org.springframework.security.core.annotation.AuthenticationPrincipal OidcUser principal,
    @RequestBody NewRobot robot
  ) {
    if (
      robot.name() == null ||
      robot.name().isBlank() ||
      robot.name().length() > 255
    ) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    byte[] bytes = new byte[32];
    new SecureRandom().nextBytes(bytes);
    String token = Base64.getUrlEncoder()
      .withoutPadding()
      .encodeToString(bytes);
    Long id = db.queryForObject(
      "INSERT INTO robot_account(owner_id,name,token_hash,can_write) VALUES (?,?,?,?) RETURNING id",
      Long.class,
      user(principal),
      robot.name().trim(),
      hash(token),
      robot.canWrite()
    );
    return Map.of("id", id, "token", token);
  }

  @DeleteMapping("/robots/{id}")
  void delete(
    @org.springframework.security.core.annotation.AuthenticationPrincipal OidcUser principal,
    @PathVariable long id
  ) {
    if (
      db.update(
        "DELETE FROM robot_account WHERE id=? AND owner_id=?",
        id,
        user(principal)
      ) == 0
    ) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
  }

  @GetMapping("/robot/me")
  Map<String, Object> robot(
    org.springframework.security.core.Authentication auth
  ) {
    if (
      auth == null || !auth.getName().startsWith("robot:")
    ) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    return db.queryForMap(
      "SELECT id,name,can_write,balance FROM robot_account WHERE id=?",
      Long.parseLong(auth.getName().substring(6))
    );
  }
}

