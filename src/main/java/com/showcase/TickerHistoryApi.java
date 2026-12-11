package com.showcase;

import java.util.List;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import static com.showcase.Tickers.SYMBOLS;

@RestController
@RequestMapping("/api/ticker-history")
class TickerHistoryApi {

    private static final Set<String> RANGES = Set.of(
            "hour", "day", "week", "month"
    );

    @GetMapping
    List<Object> history(
            @RequestParam("symbol") String symbol,
            @RequestParam("range") String range
    ) {
        if (!SYMBOLS.contains(symbol)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Unsupported symbol"
            );
        }
        if (!RANGES.contains(range)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Unsupported range"
            );
        }
        return List.of();
    }
}
