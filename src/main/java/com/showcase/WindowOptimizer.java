package com.showcase;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Replays historical EUR observations without changing accounts, positions, or transactions. */
public class WindowOptimizer {
  public record Result(TradingWindow window, int purchases, int sales, int openPurchases,
      BigDecimal realizedGainEur, BigDecimal finalGainEur, BigDecimal gainPercent,
      BigDecimal averageHotnessPercent) {}

  /** Accumulate stake-weighted metrics, including a EUR -1 result for each unsold purchase. */
  static class Metrics {
    int purchases, sales;
    BigDecimal realized = BigDecimal.ZERO, hotness = BigDecimal.ZERO;
    void add(Metrics other) {
      purchases += other.purchases;
      sales += other.sales;
      realized = realized.add(other.realized);
      hotness = hotness.add(other.hotness);
    }
    Result result(TradingWindow window) {
      int open = purchases - sales;
      BigDecimal gain = realized.subtract(BigDecimal.valueOf(open));
      return new Result(window, purchases, sales, open, realized, gain,
          purchases == 0 ? BigDecimal.ZERO : gain.multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(purchases), 10, RoundingMode.HALF_UP),
          purchases == 0 ? BigDecimal.ZERO : hotness.divide(BigDecimal.valueOf(purchases), 10, RoundingMode.HALF_UP));
    }
  }

  /** Enumerate exact decimal grid values and discard settings that could trail below cost. */
  public List<TradingWindow> windows() {
    var result = new ArrayList<TradingWindow>();
    for (int minutes = 1; minutes <= 30; minutes++)
      for (int halfPercent = 2; halfPercent <= 30; halfPercent++)
        for (int tenthPercent = 1; tenthPercent <= 50; tenthPercent++) {
          var gain = BigDecimal.valueOf(halfPercent).divide(BigDecimal.valueOf(2));
          var decrease = BigDecimal.valueOf(tenthPercent, 1);
          if (BigDecimal.ONE.add(gain.movePointLeft(2)).multiply(BigDecimal.ONE.subtract(decrease.movePointLeft(2))).compareTo(BigDecimal.ONE) > 0)
            result.add(new TradingWindow(minutes, minutes + 3, gain, decrease));
        }
    return List.copyOf(result);
  }

  /** Precompute entry signals once per duration with no access to future observations. */
  EntrySignals entries(List<TradingWindow.Sample> history, int minutes, int minimumSamples) {
    boolean[] allowed = new boolean[history.size()];
    BigDecimal[] hotness = new BigDecimal[history.size()];
    int boundary = 0, lastDecline = -1;
    boolean any = false;
    int[] changes = new int[history.size()];
    int[] groupStart = new int[history.size()];
    for (int i = 0; i < history.size(); i++) {
      if (i > 0) {
        groupStart[i] = history.get(i).time().equals(history.get(i-1).time()) ? groupStart[i-1] : i;
        int comparison = history.get(i).price().compareTo(history.get(i-1).price());
        changes[i] = changes[i-1] + (comparison == 0 ? 0 : 1);
        if (comparison < 0) lastDecline = i;
      }
      var start = history.get(i).time().minusSeconds(minutes * 60L);
      // Match the live runner: include every observation at the boundary timestamp.
      while (boundary < i && !history.get(boundary + 1).time().isAfter(start)) boundary++;
      int first = groupStart[boundary];
      allowed[i] = !history.get(first).time().isAfter(start) && lastDecline <= first
          && changes[i] - changes[first] + 1 >= minimumSamples;
      any |= allowed[i];
      if (allowed[i]) hotness[i] = TradingWindow.percent(history.get(i).price(), history.get(first).price());
    }
    return new EntrySignals(allowed, hotness, any);
  }
  record EntrySignals(boolean[] allowed, BigDecimal[] hotness, boolean any) {}

  /** Simulate one EUR 1 position at a time; a sale cannot trigger a new buy on the same tick. */
  Metrics replay(List<TradingWindow.Sample> history, TradingWindow window, EntrySignals entries) {
    var metrics = new Metrics();
    if (!entries.any()) return metrics;
    BigDecimal purchase = null, peak = null;
    for (int i = 0; i < history.size(); i++) {
      var price = history.get(i).price();
      if (purchase == null) {
        if (entries.allowed()[i]) {
          purchase = price;
          peak = price;
          metrics.purchases++;
          metrics.hotness = metrics.hotness.add(entries.hotness()[i]);
        }
      } else {
        peak = peak.max(price);
        if (window.canSell(purchase, peak, price)) {
          var proceeds = price.divide(purchase, 12, RoundingMode.HALF_UP);
          if (proceeds.compareTo(BigDecimal.ONE) > 0) {
            metrics.realized = metrics.realized.add(proceeds.subtract(BigDecimal.ONE));
            metrics.sales++;
            purchase = null;
            peak = null;
          }
        }
      }
    }
    return metrics;
  }

  /** Expose a single-window replay for inspection and deterministic strategy tests. */
  public Result evaluate(List<TradingWindow.Sample> history, TradingWindow window) {
    return replay(history, window, entries(history, window.purchaseThresholdMinimumIncreaseTime(), window.purchaseThresholdMinimumSamples())).result(window);
  }

  /** Evaluate every ticker, retaining positive ticker results and positive combined results. */
  public void optimize(Map<String, List<TradingWindow.Sample>> histories, java.util.function.BiConsumer<String, Result> save) {
    optimize(histories, save, (phase,ticker,completed,total) -> {});
  }

  @FunctionalInterface
  public interface ProgressListener {
    void update(String phase, String ticker, long completed, long total);
  }

  /** Report evaluated ticker/window pairs and aggregation work for observable batch progress. */
  public void optimize(Map<String, List<TradingWindow.Sample>> histories, java.util.function.BiConsumer<String, Result> save,
      ProgressListener progress) {
    var windows = windows();
    long completed = 0, total = (histories.size() + 1L) * windows.size();
    var totals = new HashMap<TradingWindow, Metrics>();
    for (var ticker : histories.entrySet()) {
      progress.update("REPLAYING",ticker.getKey(),completed,total);
      int minutes = -1;
      EntrySignals entry = null;
      for (var window : windows) {
        if (minutes != window.purchaseThresholdMinimumIncreaseTime()) {
          minutes = window.purchaseThresholdMinimumIncreaseTime();
          entry = entries(ticker.getValue(), minutes, minutes + 3);
        }
        var metrics = replay(ticker.getValue(), window, entry);
        totals.computeIfAbsent(window, ignored -> new Metrics()).add(metrics);
        var result = metrics.result(window);
        if (result.finalGainEur().signum() > 0) save.accept(ticker.getKey(), result);
        completed++;
        if (completed % 100 == 0) progress.update("REPLAYING",ticker.getKey(),completed,total);
      }
    }
    // Include losing tickers in combined totals; filtering before aggregation would bias results.
    progress.update("AGGREGATING","*",completed,total);
    for (var window : windows) {
      var result = totals.getOrDefault(window, new Metrics()).result(window);
      if (result.finalGainEur().signum() > 0) save.accept("*", result);
      completed++;
      if (completed % 100 == 0) progress.update("AGGREGATING","*",completed,total);
    }
    progress.update("SAVING","*",completed,total);
  }
}
