package com.showcase;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class TradingApi {

  private final TradingService service;
  private final PriceStream prices;

  /**
   * Wire trade execution and live price subscriptions into the trading API.
   */
  TradingApi(TradingService service, PriceStream prices) {
    this.service = service;
    this.prices = prices;
  }

  /**
   * GET /api/prices/stream: deliver live prices to the trading interface via SSE.
   * Disable proxy buffering and caching, then register a PriceStream subscriber.
   */
  @GetMapping(value = "/prices/stream", produces = "text/event-stream")
  org.springframework.web.servlet.mvc.method.annotation.SseEmitter stream(jakarta.servlet.http.HttpServletResponse response) {
    response.setHeader("X-Accel-Buffering", "no");
    response.setHeader("Cache-Control", "no-cache, no-transform");
    return prices.subscribe();
  }

  record Order(String symbol, String side, BigDecimal quantity) {}

  /**
   * Expose actionable trading failures to API clients.
   * Preserve the HTTP status and return the exception reason as a JSON message.
   */
  @ExceptionHandler(ResponseStatusException.class)
  org.springframework.http.ResponseEntity<Map<String, String>> handleError(ResponseStatusException error) {
    return org.springframework.http.ResponseEntity.status(error.getStatusCode())
      .body(Map.of("message", error.getReason() == null ? "Request failed" : error.getReason()));
  }

  /**
   * GET /api/holdings: show the signed-in customer their current stock positions.
   * Require an OIDC user and query positive holdings by their Google subject.
   */
  @GetMapping("/holdings")
  List<Map<String, Object>> holdings(@AuthenticationPrincipal OidcUser user) {
    if (user == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    return service.holdings(user.getSubject());
  }

  /**
   * POST /api/trades: execute a signed-in customer buy or sell order.
   * Require an OIDC identity and delegate validation and atomic settlement to the service.
   * The customer account must already have been initialized through /api/me.
   */
  @PostMapping("/trades")
  Map<String, Object> trade(
    @AuthenticationPrincipal OidcUser user,
    @RequestBody Order order
  ) {
    if (user == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    return service.trade(user.getSubject(), null, order);
  }

  /**
   * POST /api/robot/trades: allow authorized automation to buy or sell stocks.
   * Require a robot principal with ROBOT_WRITE and pass its ID to atomic settlement.
   */
  @PostMapping("/robot/trades")
  Map<String, Object> robotTrade(
    Authentication auth,
    @RequestBody Order order
  ) {
    if (
      auth == null ||
      !auth.getName().startsWith("robot:") ||
      auth
        .getAuthorities()
        .stream()
        .noneMatch(a -> a.getAuthority().equals("ROBOT_WRITE"))
    ) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    return service.trade(
      null,
      Long.parseLong(auth.getName().substring(6)),
      order
    );
  }

  /**
   * GET /api/prices/recap: supply price comparisons for the market overview.
   * Delegate retrieval of current and historical USD reference prices to the service.
   */
  @GetMapping("/prices/recap")
  List<Map<String, Object>> recap() { return service.recap(); }

  /**
   * GET /api/prices/{symbol}/history: supply recent prices for a stock detail view.
   * Delegate symbol validation and retrieval of up to 100 EUR observations.
   */
  @GetMapping("/prices/{symbol}/history")
  List<Map<String, Object>> history(@PathVariable String symbol) {
    return service.history(symbol);
  }
}

@Service
class TradingService {

  private static final Set<String> SYMBOLS = Set.of(
    "AAPL",
    "NVDA",
    "SMDS",
    "ANT",
    "SNDK",
    "SOFI",
    "SPCX",
    "T",
    "AAL",
    "INTC",
    "GRAB"
  );
  private final JdbcTemplate db;

  /**
   * Connect portfolio queries and transactional trade settlement to the database.
   */
  TradingService(JdbcTemplate db) {
    this.db = db;
  }

  /**
   * Retrieve positive customer positions for the portfolio view.
   * Join holdings to the local account identified by its Google subject.
   */
  List<Map<String, Object>> holdings(String subject) {
    return db.queryForList("SELECT h.symbol,h.quantity FROM holding h JOIN app_user u ON u.id=h.user_id WHERE u.google_subject=? AND h.quantity > 0", subject);
  }

  /**
   * Build the market overview with latest USD prices and hour/day/week/month references.
   * Select observations nearest each reference within bounded windows; missing data stays null.
   */
  List<Map<String, Object>> recap() {
    return db.queryForList("""
      SELECT symbols.symbol, current_price.price AS price, current_price.observed_at AS price_at,
        h.price AS hour_price, h.observed_at AS hour_at,
        d.price AS day_price, d.observed_at AS day_at,
        w.price AS week_price, w.observed_at AS week_at,
        m.price AS month_price, m.observed_at AS month_at
      FROM unnest(ARRAY['AAPL','NVDA','SMDS','ANT','SNDK','SOFI','SPCX','T','AAL','INTC','GRAB']) WITH ORDINALITY AS symbols(symbol, ord)
      LEFT JOIN LATERAL (SELECT price,observed_at FROM stock_price_history WHERE symbol=symbols.symbol AND currency='USD' AND observed_at <= CURRENT_TIMESTAMP ORDER BY observed_at DESC,id DESC LIMIT 1) current_price ON true
      LEFT JOIN LATERAL (SELECT price,observed_at FROM stock_price_history WHERE symbol=symbols.symbol AND currency='USD' AND observed_at BETWEEN CURRENT_TIMESTAMP - interval '90 minutes' AND CURRENT_TIMESTAMP - interval '30 minutes' ORDER BY abs(extract(epoch FROM (observed_at - (CURRENT_TIMESTAMP - interval '1 hour')))), observed_at DESC,id DESC LIMIT 1) h ON true
      LEFT JOIN LATERAL (SELECT price,observed_at FROM stock_price_history WHERE symbol=symbols.symbol AND currency='USD' AND observed_at BETWEEN CURRENT_TIMESTAMP - interval '36 hours' AND CURRENT_TIMESTAMP - interval '12 hours' ORDER BY abs(extract(epoch FROM (observed_at - (CURRENT_TIMESTAMP - interval '1 day')))), observed_at DESC,id DESC LIMIT 1) d ON true
      LEFT JOIN LATERAL (SELECT price,observed_at FROM stock_price_history WHERE symbol=symbols.symbol AND currency='USD' AND observed_at BETWEEN CURRENT_TIMESTAMP - interval '252 hours' AND CURRENT_TIMESTAMP - interval '84 hours' ORDER BY abs(extract(epoch FROM (observed_at - (CURRENT_TIMESTAMP - interval '7 days')))), observed_at DESC,id DESC LIMIT 1) w ON true
      LEFT JOIN LATERAL (SELECT price,observed_at FROM stock_price_history WHERE symbol=symbols.symbol AND currency='USD' AND observed_at BETWEEN CURRENT_TIMESTAMP - interval '46.5 days' AND CURRENT_TIMESTAMP - interval '15.5 days' ORDER BY abs(extract(epoch FROM (observed_at - (CURRENT_TIMESTAMP - interval '31 days')))), observed_at DESC,id DESC LIMIT 1) m ON true
      ORDER BY symbols.ord
      """);
  }
  /**
   * Retrieve stock detail history for supported symbols, rejecting others with 400.
   * Return the latest 100 nonfuture EUR observations in descending time and ID order.
   */
  List<Map<String, Object>> history(String symbol) {
    if (!SYMBOLS.contains(symbol)) throw new ResponseStatusException(
      HttpStatus.BAD_REQUEST,
      "Unsupported symbol"
    );
    return db.queryForList(
      "SELECT symbol,price,currency,observed_at,source FROM stock_price_history WHERE symbol=? AND currency='EUR' AND observed_at <= CURRENT_TIMESTAMP ORDER BY observed_at DESC,id DESC LIMIT 100",
      symbol
    );
  }

  /**
   * Settle a customer or robot order atomically and retain its execution record.
   * Validate the order, lock the account, and require a EUR quote from the last minute.
   * Check funds or holdings, update cash and positions, and record the priced transaction.
   * Failures roll back settlement; robot accounts must still have write permission.
   */
  @Transactional
  public Map<String, Object> trade(
    String subject,
    Long robot,
    TradingApi.Order order
  ) {
    if (
      order == null ||
      order.symbol() == null ||
      !SYMBOLS.contains(order.symbol()) ||
      !("BUY".equals(order.side()) || "SELL".equals(order.side())) ||
      order.quantity() == null ||
      order.quantity().signum() <= 0 ||
      order.quantity().scale() > 6 ||
      order.quantity().precision() > 19
    ) throw new ResponseStatusException(
      HttpStatus.BAD_REQUEST,
      "Invalid order"
    );
    Long user = null;
    if (robot == null) {
      var ids = db.queryForList(
        "SELECT id FROM app_user WHERE google_subject=? FOR UPDATE",
        Long.class,
        subject
      );
      if (ids.isEmpty()) throw new ResponseStatusException(
        HttpStatus.CONFLICT,
        "Call /api/me first"
      );
      user = ids.get(0);
    } else {
      var ids = db.queryForList(
        "SELECT id FROM robot_account WHERE id=? AND can_write=true FOR UPDATE",
        Long.class,
        robot
      );
      if (ids.isEmpty()) throw new ResponseStatusException(
        HttpStatus.FORBIDDEN
      );
    }
    var quotes = db.queryForList(
      "SELECT id,price FROM stock_price_history WHERE symbol=? AND currency='EUR' AND observed_at <= CURRENT_TIMESTAMP AND observed_at >= CURRENT_TIMESTAMP - INTERVAL '1 minute' ORDER BY observed_at DESC LIMIT 1",
      order.symbol()
    );
    if (quotes.isEmpty()) throw new ResponseStatusException(
      HttpStatus.SERVICE_UNAVAILABLE,
      "No recent EUR price available"
    );
    var quote = quotes.get(0);
    BigDecimal price = (BigDecimal) quote.get("price");
    BigDecimal total = price
      .multiply(order.quantity())
      .setScale(2, RoundingMode.HALF_UP);
    if (
      total.signum() <= 0 || total.precision() > 19
    ) throw new ResponseStatusException(
      HttpStatus.BAD_REQUEST,
      "Invalid order total"
    );
    String account = robot == null ? "app_user" : "robot_account";
    long id = robot == null ? user : robot;
    String holdings = robot == null ? "holding" : "robot_holding";
    String owner = robot == null ? "user_id" : "robot_id";
    if (order.side().equals("BUY")) {
      if (
        db.update(
          "UPDATE " +
            account +
            " SET balance=balance-? WHERE id=? AND balance>=?",
          total,
          id,
          total
        ) == 0
      ) throw new ResponseStatusException(
        HttpStatus.CONFLICT,
        "Insufficient balance"
      );
      db.update(
        "INSERT INTO " +
          holdings +
          " (" +
          owner +
          ",symbol,quantity) VALUES (?,?,?) ON CONFLICT (" +
          owner +
          ",symbol) DO UPDATE SET quantity=" +
          holdings +
          ".quantity+EXCLUDED.quantity",
        id,
        order.symbol(),
        order.quantity()
      );
    } else {
      if (
        db.update(
          "UPDATE " +
            holdings +
            " SET quantity=quantity-? WHERE " +
            owner +
            "=? AND symbol=? AND quantity>=?",
          order.quantity(),
          id,
          order.symbol(),
          order.quantity()
        ) == 0
      ) throw new ResponseStatusException(
        HttpStatus.CONFLICT,
        "Insufficient holdings"
      );
      db.update(
        "UPDATE " + account + " SET balance=balance+? WHERE id=?",
        total,
        id
      );
    }
    return db.queryForMap(
      "INSERT INTO stock_transaction(user_id,robot_id,robot_name,symbol,side,quantity,unit_price,total,price_history_id) VALUES (?,?,(SELECT name FROM robot_account WHERE id=?),?,?,?,?,?,?) RETURNING id,symbol,side,quantity,unit_price,total,created_at",
      user,
      robot,
      robot,
      order.symbol(),
      order.side(),
      order.quantity(),
      price,
      total,
      quote.get("id")
    );
  }
}
