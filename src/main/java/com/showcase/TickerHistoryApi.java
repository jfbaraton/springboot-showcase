package com.showcase;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ticker-history")
class TickerHistoryApi {

    @GetMapping
    List<Object> history() {
        return List.of();
    }
}
