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

  /**
   * Keep trading screens current without forwarding every incoming market tick.
   * Schedule pending price broadcasts every two seconds.
   */
  PriceStream() { scheduler.scheduleAtFixedRate(this::flush, 2, 2, TimeUnit.SECONDS); }

  /**
   * Open a live price subscription for a trading screen.
   * Register an emitter without a timeout, send a connection comment, and remove
   * it on completion, timeout, or error to release disconnected clients.
   */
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

  /**
   * Queue the latest market price for delivery to trading screens.
   * Atomically retain one price per symbol, ignoring observations older than
   * the pending value; the scheduled flush delivers the queued update.
   */
  void publish(String symbol, BigDecimal usd, BigDecimal eur, Instant observedAt) {
    Price price = new Price(symbol, usd, eur, observedAt.toString());
    pending.compute(symbol, (key, previous) -> previous == null || !Instant.parse(previous.observedAt()).isAfter(observedAt) ? price : previous);
  }

  /**
   * Broadcast queued price updates to all subscribed trading screens.
   * Remove each pending value only if unchanged, preserving concurrent replacements.
   * Send named price SSE events and remove clients whose delivery fails.
   */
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

  /**
   * Release live price resources when the application shuts down.
   * Stop scheduled broadcasts immediately and complete every client emitter.
   */
  @PreDestroy void stop() { scheduler.shutdownNow(); clients.forEach(SseEmitter::complete); }
}
