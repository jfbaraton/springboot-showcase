package com.showcase;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Defines the entry momentum and profitable trailing exit rules for one ticker. */
public record TradingWindow(int purchaseThresholdMinimumIncreaseTime,
    int purchaseThresholdMinimumSamples, BigDecimal saleMinimumIncreaseProcent,
    BigDecimal saleMaximumDecreaseProcent) {
  public record Sample(BigDecimal price, Instant time) {}

  /** Reject settings whose earliest trailing trigger could fall below the purchase price. */
  public TradingWindow {
    if (purchaseThresholdMinimumIncreaseTime < 1 || purchaseThresholdMinimumIncreaseTime > 10080
        || purchaseThresholdMinimumSamples < 2 || purchaseThresholdMinimumSamples > 100000
        || saleMinimumIncreaseProcent == null || saleMaximumDecreaseProcent == null
        || saleMinimumIncreaseProcent.signum() <= 0 || saleMinimumIncreaseProcent.compareTo(new BigDecimal("10000")) > 0
        || saleMaximumDecreaseProcent.signum() <= 0 || saleMaximumDecreaseProcent.compareTo(new BigDecimal("100")) >= 0
        || BigDecimal.ONE.add(saleMinimumIncreaseProcent.movePointLeft(2))
            .multiply(BigDecimal.ONE.subtract(saleMaximumDecreaseProcent.movePointLeft(2))).compareTo(BigDecimal.ONE) <= 0)
      throw new IllegalArgumentException("Use positive thresholds with (1 + gain/100) * (1 - decrease/100) > 1; at least 1 minute and 2 distinct samples required.");
  }

  /** Require full time coverage, no declines, and enough distinct prices before entry. */
  public boolean canPurchase(List<Sample> samples) {
    if (samples.size() < purchaseThresholdMinimumSamples) return false;
    var first = samples.get(0);
    var last = samples.get(samples.size() - 1);
    if (first.time().isAfter(last.time().minusSeconds(purchaseThresholdMinimumIncreaseTime * 60L))) return false;
    for (int i = 1; i < samples.size(); i++)
      if (samples.get(i).price().compareTo(samples.get(i - 1).price()) < 0) return false;
    return samples.stream().map(s -> s.price().stripTrailingZeros()).distinct().count() >= purchaseThresholdMinimumSamples;
  }

  /** Measure the percentage rise across the same samples used for entry validation. */
  public BigDecimal hotness(List<Sample> samples) {
    return percent(samples.get(samples.size() - 1).price(), samples.get(0).price());
  }

  /** Sell only after arming, a strict trailing pullback, and the required current profit. */
  public boolean canSell(BigDecimal purchase, BigDecimal peak, BigDecimal current) {
    return current.compareTo(purchase) > 0
        && current.subtract(purchase).multiply(new BigDecimal("100")).compareTo(purchase.multiply(saleMinimumIncreaseProcent)) >= 0
        && peak.subtract(purchase).multiply(new BigDecimal("100")).compareTo(purchase.multiply(saleMinimumIncreaseProcent)) >= 0
        && peak.subtract(current).multiply(new BigDecimal("100"))
            .compareTo(peak.multiply(saleMaximumDecreaseProcent)) > 0;
  }

  /** Express price performance relative to its starting value without currency rounding. */
  public static BigDecimal percent(BigDecimal value, BigDecimal start) {
    return value.subtract(start).multiply(new BigDecimal("100")).divide(start, 10, java.math.RoundingMode.HALF_UP);
  }
}
