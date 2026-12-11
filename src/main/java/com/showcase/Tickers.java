package com.showcase;

import java.util.List;

final class Tickers {

  static final List<String> SYMBOLS = List.of(
    "AAPL", "NVDA", "SMDS", "ANT", "SNDK", "SOFI",
    "SPCX", "T", "AAL", "INTC", "GRAB"
  );

  private Tickers() {}

  static boolean supports(String symbol) {
    return symbol != null && SYMBOLS.contains(symbol);
  }
}
