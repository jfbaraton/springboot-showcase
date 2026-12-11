package com.showcase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class FinnhubFeed implements WebSocket.Listener {

  private static final Logger log = LoggerFactory.getLogger(FinnhubFeed.class);
  private static final List<String> SYMBOLS = List.of(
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
  private static final Set<String> ALLOWED = Set.copyOf(SYMBOLS);
  private final JdbcTemplate db;
  private final PriceStream prices;
  private final ObjectMapper json;
  private final String key;
  private final HttpClient client = HttpClient.newHttpClient();
  private final ScheduledExecutorService scheduler =
    Executors.newSingleThreadScheduledExecutor();
  private final AtomicBoolean stopped = new AtomicBoolean();
  private final StringBuilder buffer = new StringBuilder();
  private volatile WebSocket socket;

  /**
   * Wire market data persistence, live delivery, JSON parsing, and feed credentials.
   * Spring supplies the API key from configuration, defaulting to an empty value.
   */
  FinnhubFeed(
    JdbcTemplate db,
    PriceStream prices,
    ObjectMapper json,
    @Value("${FINNHUB_API_KEY:}") String key
  ) {
    this.db = db;
    this.prices = prices;
    this.json = json;
    this.key = key;
  }

  /**
   * Start market data ingestion after Spring initializes the feed.
   * Connect when an API key is configured; otherwise log that ingestion is disabled.
   */
  @PostConstruct
  void start() {
    if (key.isBlank()) {
      log.warn("FINNHUB_API_KEY is empty; market feed disabled");
      return;
    }
    connect();
  }

  /**
   * Establish the external price feed used by trading and market views.
   * Open an asynchronous Finnhub WebSocket with the encoded API key and this listener.
   * Skip connections after shutdown and schedule a retry when connection setup fails.
   */
  private void connect() {
    if (stopped.get()) return;
    URI uri = URI.create(
      "wss://ws.finnhub.io?token=" +
        URLEncoder.encode(key, StandardCharsets.UTF_8)
    );
    client
      .newWebSocketBuilder()
      .buildAsync(uri, this)
      .whenComplete((ws, error) -> {
        if (error != null) {
          log.warn("Finnhub connection failed; retrying " + error.getMessage());
          retry();
        } else {
          log.warn("OK connected to finnhub socket");
        }
      });
  }

  /**
   * Restore market data availability after a feed failure or disconnection.
   * Schedule another connection attempt in ten seconds unless shutdown has begun.
   */
  private void retry() {
    if (!stopped.get()) scheduler.schedule(this::connect, 10, TimeUnit.SECONDS);
  }

  /**
   * Subscribe the connected feed to all stocks supported by the application.
   * Retain the socket for shutdown, send each subscription, and request a message.
   */
  @Override
  public void onOpen(WebSocket ws) {
    socket = ws;
    log.info("Finnhub market feed connected");
    for (String symbol : SYMBOLS)
      ws.sendText(
        "{\"type\":\"subscribe\",\"symbol\":\"" + symbol + "\"}",
        true
      );
    ws.request(1);
  }

  /**
   * Process incoming market updates for price history and live trading screens.
   * Assemble WebSocket text fragments, parse complete JSON messages, and record trades.
   * Log feed or parsing errors, then request the next message to continue ingestion.
   */
  @Override
  public CompletionStage<?> onText(
    WebSocket ws,
    CharSequence data,
    boolean last
  ) {
    buffer.append(data);
    //log.warn("Finnhub sent " + data.toString());
    if (last) {
      String message = buffer.toString();
      buffer.setLength(0);
      //log.warn("Finnhub AT LAST " + message);
      try {
        JsonNode root = json.readTree(message);
        if (
          "trade".equals(root.path("type").asText()) &&
          root.path("data").isArray()
        ) for (JsonNode trade : root.path("data")) record(trade);
        else if ("error".equals(root.path("type").asText())) log.warn(
          "Finnhub reported a feed error"
        );
      } catch (Exception e) {
        log.warn(
          "Could not process Finnhub message: {}",
          e.getClass().getSimpleName()
        );
      }
    }
    ws.request(1);
    return null;
  }

  /**
   * Store usable market observations for charts and trade pricing, then notify screens.
   * Validate the supported symbol, positive price, numeric limits, and timestamp.
   * Convert USD to EUR using the fixed 1.08 divisor, insert both currency observations,
   * and publish only after storage succeeds; log storage or publication failures.
   */
  private void record(JsonNode trade) {
    String symbol = trade.path("s").asText();
    JsonNode p = trade.path("p"),
      t = trade.path("t");
    if (
      !ALLOWED.contains(symbol) || !p.isNumber() || !t.isIntegralNumber()
    ) return;
    BigDecimal price = p.decimalValue();
    long timestamp = t.asLong();
    if (
      price.signum() <= 0 ||
      price.precision() > 19 ||
      price.scale() > 6 ||
      timestamp <= 0
    ) return;
    try {
      BigDecimal eur = price.divide(new BigDecimal("1.08"), 6, java.math.RoundingMode.HALF_UP);
      db.update(
        "INSERT INTO stock_price_history(symbol,price,currency,observed_at,source) VALUES (?,?,?,?,?),(?,?,?,?,?)",
        symbol,
        price,
        "USD",
        Timestamp.from(Instant.ofEpochMilli(timestamp)),
        "finnhub-websocket",
        symbol,
        eur,
        "EUR",
        Timestamp.from(Instant.ofEpochMilli(timestamp)),
        "finnhub-usd-eur-1.08"
      );
      prices.publish(symbol, price, eur, Instant.ofEpochMilli(timestamp));
    } catch (Exception e) {
      log.warn(
        "Could not store Finnhub trade for {}: {}",
        symbol,
        e.getClass().getSimpleName()
      );
    }
  }

  /**
   * Recover market data delivery when Finnhub closes the connection.
   * Log the close status and schedule reconnection unless shutdown has begun.
   */
  @Override
  public CompletionStage<?> onClose(WebSocket ws, int status, String reason) {
    log.warn("Finnhub feed closed ({}); retrying", status);
    retry();
    return null;
  }

  /**
   * Recover market data delivery after a WebSocket listener error.
   * Log the failure and schedule reconnection unless shutdown has begun.
   */
  @Override
  public void onError(WebSocket ws, Throwable error) {
    log.warn("Finnhub feed error; retrying");
    retry();
  }

  /**
   * Release feed resources and prevent reconnection during application shutdown.
   * Mark the feed stopped, cancel scheduled work, and abort the retained socket.
   */
  @PreDestroy
  void stop() {
    stopped.set(true);
    scheduler.shutdownNow();
    WebSocket ws = socket;
    if (ws != null) ws.abort();
  }
}
