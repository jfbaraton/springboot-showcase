package com.showcase;

import jakarta.annotation.PreDestroy;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Component
class PriceStream {
  record Price(String symbol, BigDecimal usd, BigDecimal eur, String observedAt) {}
  private final Map<String, Price> pending = new ConcurrentHashMap<>();
  private final CopyOnWriteArrayList<SseEmitter> clients = new CopyOnWriteArrayList<>();
  private final java.util.concurrent.ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

  PriceStream() { scheduler.scheduleAtFixedRate(this::flush, 2, 2, TimeUnit.SECONDS); }

  SseEmitter subscribe() {
    SseEmitter emitter = new SseEmitter(0L);
    clients.add(emitter);
    emitter.onCompletion(() -> clients.remove(emitter));
    emitter.onTimeout(() -> clients.remove(emitter));
    emitter.onError(error -> clients.remove(emitter));
    try { emitter.send(SseEmitter.event().comment("connected")); }
    catch (java.io.IOException error) { clients.remove(emitter); emitter.completeWithError(error); }
    return emitter;
  }

  void publish(String symbol, BigDecimal usd, BigDecimal eur, Instant observedAt) {
    Price price = new Price(symbol, usd, eur, observedAt.toString());
    pending.compute(symbol, (key, previous) -> previous == null || !Instant.parse(previous.observedAt()).isAfter(observedAt) ? price : previous);
  }

  private void flush() {
    for (var entry : pending.entrySet()) {
      Price price = entry.getValue();
      if (!pending.remove(entry.getKey(), price)) continue;
      for (SseEmitter emitter : clients) {
        try { emitter.send(SseEmitter.event().name("price").data(price)); }
        catch (Exception error) { clients.remove(emitter); emitter.complete(); }
      }
    }
  }

  @PreDestroy void stop() { scheduler.shutdownNow(); clients.forEach(SseEmitter::complete); }
}
