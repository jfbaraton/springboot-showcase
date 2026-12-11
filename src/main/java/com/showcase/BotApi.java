package com.showcase;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/bots")
class BotApi {
  private static final java.util.Set<String> SYMBOLS = java.util.Set.of("AAPL","NVDA","SMDS","ANT","SNDK","SOFI","SPCX","T","AAL","INTC","GRAB");
  private final JdbcTemplate db;
  BotApi(JdbcTemplate db) { this.db = db; }
  record Settings(String symbol, boolean enabled, TradingWindow window) {}

  /** List owned robot strategies, including credential-only robots awaiting configuration. */
  @GetMapping
  List<Map<String,Object>> list(@AuthenticationPrincipal OidcUser user) {
    return db.queryForList("SELECT r.id,r.name,r.can_write,r.balance,b.symbol,b.enabled,b.increase_minutes,b.minimum_samples,b.minimum_gain,b.trailing_decrease FROM robot_account r LEFT JOIN trading_bot b ON b.robot_id=r.id JOIN app_user u ON u.id=r.owner_id WHERE u.google_subject=? ORDER BY r.id", subject(user));
  }

  /** Save one ticker and window per owned robot; open positions retain their original exit rules. */
  @PutMapping("/{id}")
  @Transactional
  void save(@AuthenticationPrincipal OidcUser user, @PathVariable long id, @RequestBody Settings settings) {
    var owner = db.queryForList("SELECT r.* FROM robot_account r JOIN app_user u ON u.id=r.owner_id WHERE r.id=? AND u.google_subject=? FOR UPDATE OF r", id, subject(user));
    if (owner.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    if (settings.window()==null || !SYMBOLS.contains(settings.symbol()==null ? "" : settings.symbol())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose a supported ticker and a valid window");
    if (settings.enabled() && !Boolean.TRUE.equals(owner.get(0).get("can_write"))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Trading requires a write-enabled robot");
    if (!db.queryForList("SELECT id FROM bot_purchase WHERE robot_id=? AND sale_price IS NULL AND symbol<>?",id,settings.symbol()).isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT,"Close the active purchase before changing ticker");
    var w=settings.window();
    db.update("INSERT INTO trading_bot(robot_id,symbol,enabled,increase_minutes,minimum_samples,minimum_gain,trailing_decrease) VALUES (?,?,?,?,?,?,?) ON CONFLICT(robot_id) DO UPDATE SET symbol=EXCLUDED.symbol,enabled=EXCLUDED.enabled,increase_minutes=EXCLUDED.increase_minutes,minimum_samples=EXCLUDED.minimum_samples,minimum_gain=EXCLUDED.minimum_gain,trailing_decrease=EXCLUDED.trailing_decrease",
        id,settings.symbol(),settings.enabled(),w.purchaseThresholdMinimumIncreaseTime(),w.purchaseThresholdMinimumSamples(),w.saleMinimumIncreaseProcent(),w.saleMaximumDecreaseProcent());
  }

  /** Return all strategy purchases and exits; open positions carry the requested -100% result. */
  @GetMapping("/{id}/purchases")
  List<Map<String,Object>> purchases(@AuthenticationPrincipal OidcUser user,@PathVariable long id) {
    if (db.queryForList("SELECT r.id FROM robot_account r JOIN app_user u ON u.id=r.owner_id WHERE r.id=? AND u.google_subject=?",id,subject(user)).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    return db.queryForList("SELECT *,CASE WHEN sale_price IS NULL THEN -100 ELSE (sale_price/purchase_price-1)*100 END AS gain_percent,COALESCE(proceeds,0)-cost AS result_eur FROM bot_purchase WHERE robot_id=? ORDER BY purchase_at DESC,id DESC",id);
  }

  /** Return readable configuration errors to the bot editor. */
  @ExceptionHandler({org.springframework.http.converter.HttpMessageNotReadableException.class, IllegalArgumentException.class})
  org.springframework.http.ResponseEntity<Map<String,String>> invalid(Exception error) {
    return org.springframework.http.ResponseEntity.badRequest().body(Map.of("message","Invalid trading window: use positive thresholds, at least 1 minute and 2 samples, and (1 + gain/100) * (1 - decrease/100) > 1."));
  }

  @ExceptionHandler(ResponseStatusException.class)
  org.springframework.http.ResponseEntity<Map<String,String>> failed(ResponseStatusException error) {
    return org.springframework.http.ResponseEntity.status(error.getStatusCode()).body(Map.of("message",error.getReason()==null ? "Request failed" : error.getReason()));
  }

  /** Restrict management to browser customers authenticated through OIDC. */
  private String subject(OidcUser user) {
    if(user==null) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    return user.getSubject();
  }
}
