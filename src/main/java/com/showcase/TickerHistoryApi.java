package com.showcase;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/ticker-history")
class TickerHistoryApi {

    private final JdbcTemplate db;

    private static final Set<String> RANGES = Set.of(
            "hour", "day", "week", "month"
    );
    TickerHistoryApi(JdbcTemplate db) {
        this.db = db;
    }

    @GetMapping
    List<Map<String, Object>> history(
            @RequestParam("symbol") String symbol,
            @RequestParam("range") String range
    ) {
        if (!Tickers.supports(symbol)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Unsupported symbol"
            );
        }
        if (!RANGES.contains(range)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Unsupported range"
            );
        }
        String rangeExpression = "";
        switch (range) {
            case "hour":
                rangeExpression = " observed_at >= CURRENT_TIMESTAMP - interval '61 minutes' ";
                break;
            case "day":
                rangeExpression = " observed_at >= CURRENT_TIMESTAMP - interval '25 hours' ";
                break;
            case "week":
                rangeExpression = " observed_at >= CURRENT_TIMESTAMP - interval '8 days' ";
                break;
            case "month":
                rangeExpression = " observed_at >= CURRENT_TIMESTAMP - interval '32 days' ";
                break;
            default:
                throw new RuntimeException("range not implemented");
        }
        return db.queryForList("""
          SELECT id,symbol, price, currency, observed_at, recorded_at, source FROM stock_price_history WHERE symbol= ? AND currency='USD' AND """+rangeExpression+
             "ORDER BY observed_at ASC,id ASC", symbol);
    }
}
