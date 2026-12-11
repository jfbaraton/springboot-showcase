package com.showcase;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TradingWindowTest {
  private final TradingWindow window = new TradingWindow(5,3,new BigDecimal("5"),new BigDecimal("1"));
  private TradingWindow.Sample sample(String price, long seconds) {
    return new TradingWindow.Sample(new BigDecimal(price),Instant.EPOCH.plusSeconds(seconds));
  }
  @Test void requiresFullDurationDistinctPricesAndNoDeclines() {
    assertTrue(window.canPurchase(List.of(sample("100",0),sample("101",150),sample("102",300))));
    assertFalse(window.canPurchase(List.of(sample("100",1),sample("101",150),sample("102",300))));
    assertFalse(window.canPurchase(List.of(sample("100",0),sample("100",150),sample("102",300))));
    assertFalse(window.canPurchase(List.of(sample("100",0),sample("99",150),sample("102",300))));
    assertFalse(window.canPurchase(List.of()));
  }
  @Test void hotnessUsesTheEntryWindowIncrease() {
    assertEquals(0, new BigDecimal("2").compareTo(window.hotness(List.of(sample("100",0),sample("102",300)))));
  }
  @Test void requiresStrictPullbackAndMinimumCurrentProfit() {
    assertFalse(window.canSell(new BigDecimal("100"),new BigDecimal("110"),new BigDecimal("108.9")));
    assertTrue(window.canSell(new BigDecimal("100"),new BigDecimal("110"),new BigDecimal("108.8")));
    assertFalse(window.canSell(new BigDecimal("100"),new BigDecimal("110"),new BigDecimal("104")));
    assertFalse(window.canSell(new BigDecimal("100"),new BigDecimal("110"),new BigDecimal("99")));
    assertFalse(window.canSell(new BigDecimal("100"),new BigDecimal("104"),new BigDecimal("102")));
    assertFalse(window.canSell(new BigDecimal("100"),new BigDecimal("110"),new BigDecimal("104.999999999999")));
  }
  @Test void rejectsUnsafeOrInvalidSettings() {
    assertThrows(IllegalArgumentException.class, () -> new TradingWindow(5,3,new BigDecimal("5"),new BigDecimal("5")));
    assertThrows(IllegalArgumentException.class, () -> new TradingWindow(5,3,new BigDecimal("100"),new BigDecimal("50")));
    assertThrows(IllegalArgumentException.class, () -> new TradingWindow(0,3,new BigDecimal("5"),BigDecimal.ONE));
    assertThrows(IllegalArgumentException.class, () -> new TradingWindow(5,1,new BigDecimal("5"),BigDecimal.ONE));
    assertThrows(IllegalArgumentException.class, () -> new TradingWindow(5,3,null,BigDecimal.ONE));
  }
}
