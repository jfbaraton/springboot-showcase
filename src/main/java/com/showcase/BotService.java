package com.showcase;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BotService {
  private final JdbcTemplate db;
  public BotService(JdbcTemplate db) { this.db = db; }

  /** Serialize each bot's processing so concurrent batch runs cannot spend twice. */
  @Transactional
  public void tick(long id) {
    var accounts = db.queryForList("SELECT * FROM robot_account WHERE id=? FOR UPDATE", id);
    if (accounts.isEmpty()) return;
    var configs = db.queryForList("SELECT * FROM trading_bot WHERE robot_id=? AND enabled=true", id);
    if (configs.isEmpty() || !Boolean.TRUE.equals(accounts.get(0).get("can_write"))) return;
    var c = configs.get(0);
    var window = window(c);
    var rows = db.queryForList("SELECT id,price,observed_at FROM stock_price_history WHERE symbol=? AND currency='EUR' AND observed_at<=CURRENT_TIMESTAMP AND (observed_at,id)>(?,?) ORDER BY observed_at,id LIMIT 2000",
        c.get("symbol"), c.get("last_observed_at"), c.get("last_price_id"));
    for (var quote : rows) {
      var price = (BigDecimal) quote.get("price");
      var time = ((Timestamp) quote.get("observed_at")).toInstant();
      var open = db.queryForList("SELECT * FROM bot_purchase WHERE robot_id=? AND sale_price IS NULL", id);
      if (!open.isEmpty()) {
        var p = open.get(0);
        var peak = ((BigDecimal)p.get("peak_price")).max(price);
        db.update("UPDATE bot_purchase SET peak_price=? WHERE id=?", peak, p.get("id"));
        var exit = new TradingWindow(1, 2, (BigDecimal)p.get("minimum_gain"), (BigDecimal)p.get("trailing_decrease"));
        // Historical observations update the peak; executions require a fresh live quote.
        if (time.isAfter(Instant.now().minusSeconds(60)) && exit.canSell((BigDecimal)p.get("purchase_price"), peak, price)) {
          var proceeds = price.divide((BigDecimal)p.get("purchase_price"), 12, RoundingMode.HALF_UP);
          if (proceeds.compareTo(BigDecimal.ONE) > 0) {
            db.update("UPDATE bot_purchase SET sale_price=?,sale_at=?,sale_price_id=?,proceeds=? WHERE id=?", price, quote.get("observed_at"), quote.get("id"), proceeds, p.get("id"));
            db.update("UPDATE robot_account SET balance=balance+? WHERE id=?", proceeds, id);
          }
        }
      } else if (time.isAfter(Instant.now().minusSeconds(60))) {
        var start = time.minusSeconds(window.purchaseThresholdMinimumIncreaseTime() * 60L);
        // Include the observation at/before the window boundary to prove full duration coverage.
        var samples = db.query("SELECT price,observed_at FROM stock_price_history WHERE symbol=? AND currency='EUR' AND (observed_at,id)<= (?,?) AND observed_at >= COALESCE((SELECT observed_at FROM stock_price_history WHERE symbol=? AND currency='EUR' AND observed_at<=? ORDER BY observed_at DESC,id DESC LIMIT 1),?) ORDER BY observed_at,id",
            (rs, n) -> new TradingWindow.Sample(rs.getBigDecimal(1), rs.getTimestamp(2).toInstant()),
            c.get("symbol"), quote.get("observed_at"), quote.get("id"), c.get("symbol"), Timestamp.from(start), Timestamp.from(start));
        if (window.canPurchase(samples) && db.update("UPDATE robot_account SET balance=balance-1 WHERE id=? AND balance>=1", id) == 1) {
          db.update("INSERT INTO bot_purchase(robot_id,symbol,purchase_price,purchase_at,purchase_price_id,quantity,hotness,peak_price,minimum_gain,trailing_decrease) VALUES (?,?,?,?,?,?,?,?,?,?)",
              id, c.get("symbol"), price, quote.get("observed_at"), quote.get("id"), BigDecimal.ONE.divide(price, 18, RoundingMode.DOWN), window.hotness(samples), price, c.get("minimum_gain"), c.get("trailing_decrease"));
        }
      }
      db.update("UPDATE trading_bot SET last_price_id=?,last_observed_at=? WHERE robot_id=?", quote.get("id"), quote.get("observed_at"), id);
    }
  }

  /** Reconstruct the validated business rules from persisted bot settings. */
  static TradingWindow window(Map<String, Object> c) {
    return new TradingWindow(((Number)c.get("increase_minutes")).intValue(), ((Number)c.get("minimum_samples")).intValue(),
        (BigDecimal)c.get("minimum_gain"), (BigDecimal)c.get("trailing_decrease"));
  }
}
