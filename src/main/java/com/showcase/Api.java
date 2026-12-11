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

  /**
   * Configure browser login and robot access for protected API operations.
   * Public assets and CSRF bootstrap remain accessible; robot routes bypass CSRF.
   * Spring OAuth2 filters establish browser sessions; a separate filter authenticates robot tokens.
   */
  // Register the security filter chain that handles OAuth2 login and protects API requests.
  @Bean
  SecurityFilterChain security(
    HttpSecurity http,
    JdbcTemplate db
  ) throws Exception {
    http
      // After authentication filters run, require an authenticated principal for API access.
      // Browser requests use the OAuth2 session; robot routes can use bearer authentication.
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
      // Spring supplies these OAuth2 endpoints through filters, without controller methods:
      // /oauth2/authorization/google starts login: save the request/state and redirect to Google.
      // /login/oauth2/code/google receives the browser callback with the code and state.
      // The OAuth2 login filter validates state, exchanges the code, and validates the OIDC identity.
      // Successful login establishes a browser session and always redirects to the home page.
      .oauth2Login(o -> o.defaultSuccessUrl("/", true))
      // Robot endpoints require an explicit Authorization bearer token, not browser cookies.
      // Browsers do not attach that token automatically, so these calls do not need CSRF tokens.
      // Browser/session endpoints keep CSRF protection; OAuth2 callbacks use state validation.
      .csrf(c -> c.ignoringRequestMatchers("/api/robot/**"))
      // Check robot bearer tokens before the UsernamePasswordAuthenticationFilter position.
      // This filter runs for all requests, authenticates only robot routes, then continues the chain.
      // The class sets filter order; browser login here uses OAuth2, not a password-login fallback.
      .addFilterBefore(
        // This custom filter handles robot credentials, independently of Google OAuth2 login.
        new OncePerRequestFilter() {
          /**
           * Authenticate automation requests to /api/robot/ using bearer tokens.
           * Hash the supplied token, load its robot account, and set read/write authority
           * before continuing the security filter chain.
           */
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
        // Place robot authentication early enough to populate the security context before
        // anonymous authentication and authorization checks. This standard authentication
        // position provides that ordering; it does not require password login to be enabled.
        UsernamePasswordAuthenticationFilter.class
      );
    return http.build();
  }
}

@RestController
@RequestMapping("/api")
class Api {

  private final JdbcTemplate db;

  /**
   * Connect account and robot operations to the application database.
   */
  Api(JdbcTemplate db) {
    this.db = db;
  }

  /**
   * Protect robot credentials by deriving a SHA-256 hexadecimal token hash.
   * Used both when storing newly issued tokens and authenticating bearer requests.
   */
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

  /**
   * Resolve the signed-in customer to a local account for account operations.
   * Reject missing OIDC identity; upsert the Google subject and email and return its ID.
   */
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

  /**
   * GET /api/me: initialize or refresh the signed-in customer account.
   * Upsert the OIDC identity, then return its balance, email, ID, and display name.
   * Clients must initialize this account before submitting customer trades.
   */
  @GetMapping("/me")
  Map<String, Object> me(
    @org.springframework.security.core.annotation.AuthenticationPrincipal OidcUser principal
  ) {
    var account = new java.util.HashMap<>(db.queryForMap("SELECT id,email,balance FROM app_user WHERE id=?", user(principal)));
    String name = principal.getFullName();
    account.put("name", name == null || name.isBlank() ? principal.getEmail() : name);
    return account;
  }

  /**
   * GET /api/robots: list automation accounts managed by the signed-in customer.
   * Resolve the owner and query only their robots, including permissions and balances.
   */
  @GetMapping("/robots")
  List<Map<String, Object>> robots(
    @org.springframework.security.core.annotation.AuthenticationPrincipal OidcUser principal
  ) {
    return db.queryForList(
      "SELECT id,name,can_write,balance FROM robot_account WHERE owner_id=? ORDER BY id",
      user(principal)
    );
  }

  /**
   * GET /api/csrf: bootstrap CSRF protection for browser mutations.
   * Expose the Spring-managed token so clients can include it in subsequent requests.
   */
  @GetMapping("/csrf")
  Map<String, String> csrf(
    org.springframework.security.web.csrf.CsrfToken token
  ) {
    return Map.of("token", token.getToken());
  }

  record NewRobot(String name, boolean canWrite) {}

  /**
   * POST /api/robots: provision an automation account with read or write access.
   * Validate its name, generate a random bearer token, and store only its hash.
   * Return the robot ID and plaintext token once for the owner to retain.
   */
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

  /**
   * DELETE /api/robots/{id}: remove an owned automation account and revoke its token.
   * Delete by both robot ID and current owner; return 404 if no owned account matches.
   */
  @DeleteMapping("/robots/{id}")
  void delete(
    @org.springframework.security.core.annotation.AuthenticationPrincipal OidcUser principal,
    @PathVariable long id
  ) {
    if (!db.queryForList("SELECT p.id FROM bot_purchase p JOIN robot_account r ON r.id=p.robot_id WHERE r.id=? AND r.owner_id=? LIMIT 1", id, user(principal)).isEmpty())
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Pause this bot instead: its purchase history must be retained");
    if (
      db.update(
        "DELETE FROM robot_account WHERE id=? AND owner_id=?",
        id,
        user(principal)
      ) == 0
    ) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
  }

  /**
   * GET /api/robot/me: let an authenticated robot inspect its account and balance.
   * Require a robot principal and load the account identified by its authenticated ID.
   */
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

