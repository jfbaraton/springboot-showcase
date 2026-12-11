package com.showcase;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WindowOptimizerTest {
  private final WindowOptimizer optimizer = new WindowOptimizer();
  private final TradingWindow window = new TradingWindow(1,3,new BigDecimal("5"),new BigDecimal("1.0"));
  private List<TradingWindow.Sample> history(String... prices) {
    var result = new ArrayList<TradingWindow.Sample>();
    for (int i=0;i<prices.length;i++) result.add(new TradingWindow.Sample(new BigDecimal(prices[i]),Instant.EPOCH.plusSeconds(i*20L)));
    return result;
  }
  @Test void gridUsesExactBoundsStepsAndSafeCombinations() {
    var windows = optimizer.windows();
    assertTrue(windows.contains(new TradingWindow(1,3,BigDecimal.ONE,new BigDecimal("0.1"))));
    assertTrue(windows.contains(new TradingWindow(30,3,new BigDecimal("15"),new BigDecimal("5.0"))));
    assertTrue(windows.contains(new TradingWindow(1,3,new BigDecimal("1.5"),new BigDecimal("0.1"))));
    assertTrue(windows.stream().allMatch(w -> w.purchaseThresholdMinimumSamples()==3));
    long expected = 0;
    for(int half=2;half<=30;half++) for(int tenth=1;tenth<=50;tenth++)
      if((200+half)*(1000-tenth)>200000) expected+=30;
    assertEquals(expected,windows.size());
    assertEquals(windows.size(),windows.stream().distinct().count());
  }
  @Test void settlesOneEuroAndMeasuresEntryHotnessWithoutReentryOnTheSaleTick() {
    var result=optimizer.evaluate(history("100","101","102","103","120","118"),window);
    assertEquals(1,result.purchases());
    assertEquals(1,result.sales());
    assertEquals(0,result.openPurchases());
    assertEquals(0,new BigDecimal("3").compareTo(result.averageHotnessPercent()));
    assertEquals(0,new BigDecimal("0.145631067961").compareTo(result.finalGainEur()));
    assertEquals(0,new BigDecimal("14.5631067961").compareTo(result.gainPercent()));
  }
  @Test void anUnsoldPositionCostsOneEuroAndCannotBeBoughtAgain() {
    var result=optimizer.evaluate(history("100","101","102","103","104","105","106"),window);
    assertEquals(1,result.purchases());
    assertEquals(0,result.sales());
    assertEquals(1,result.openPurchases());
    assertEquals(0,new BigDecimal("-1").compareTo(result.finalGainEur()));
    assertEquals(0,new BigDecimal("-100").compareTo(result.gainPercent()));
  }
  @Test void lossesAreIncludedBeforeFilteringCombinedSummaries() {
    var saved = new ArrayList<String>();
    optimizer.optimize(Map.of("WIN",history("100","101","102","103","120","118"),
        "OPEN",history("100","101","102","103","104","105")),(ticker,result) -> {
          assertTrue(result.finalGainEur().signum()>0);
          saved.add(ticker);
        });
    assertTrue(saved.contains("WIN"));
    assertFalse(saved.contains("OPEN"));
    assertFalse(saved.contains("*"));
  }
  @Test void combinedSummaryWeightsHotnessAndGainByPurchases() {
    var results = new ArrayList<WindowOptimizer.Result>();
    optimizer.optimize(Map.of("A",history("100","101","102","103","120","118"),
        "B",history("100","101","102","103","120","118")),(ticker,result) -> {
          if(ticker.equals("*") && result.window().equals(window)) results.add(result);
        });
    assertEquals(1,results.size());
    assertEquals(2,results.get(0).purchases());
    assertEquals(0,new BigDecimal("0.291262135922").compareTo(results.get(0).finalGainEur()));
    assertEquals(0,new BigDecimal("3").compareTo(results.get(0).averageHotnessPercent()));
  }
  @Test void optimizedSignalsMatchBusinessRulesIncludingDuplicateTimesAndPlateaus() {
    var data=history("100","101","101","102","103","99","100","101","102","103","104");
    data.set(2,new TradingWindow.Sample(new BigDecimal("101.5"),data.get(1).time()));
    var signals=optimizer.entries(data,1,3);
    for(int i=0;i<data.size();i++) {
      var start=data.get(i).time().minusSeconds(60);
      Instant boundary=null;
      for(int j=0;j<=i;j++) if(!data.get(j).time().isAfter(start)) boundary=data.get(j).time();
      int first=0;
      if(boundary!=null) while(first<i && data.get(first).time().isBefore(boundary)) first++;
      var samples=data.subList(first,i+1);
      assertEquals(window.canPurchase(samples),signals.allowed()[i],"Observation "+i);
    }
  }
  @Test void reportsMonotonicWorkThroughReplayAggregationAndSaving() {
    long[] previous = {0}, total = {0};
    var phases = new ArrayList<String>();
    optimizer.optimize(Map.of("A",history("100","101","102","103")),(ticker,result) -> {},
        (phase,ticker,completed,expected) -> {
          assertTrue(completed >= previous[0]);
          assertTrue(completed <= expected);
          previous[0] = completed;
          total[0] = expected;
          phases.add(phase);
        });
    assertEquals(optimizer.windows().size() * 2L, total[0]);
    assertEquals(total[0], previous[0]);
    assertTrue(phases.contains("REPLAYING"));
    assertTrue(phases.contains("AGGREGATING"));
    assertEquals("SAVING",phases.get(phases.size()-1));
  }

  @Test void threeDistinctSamplesSufficeForALongWindow() {
    var data=List.of(new TradingWindow.Sample(new BigDecimal("100"),Instant.EPOCH),
        new TradingWindow.Sample(new BigDecimal("101"),Instant.EPOCH.plusSeconds(900)),
        new TradingWindow.Sample(new BigDecimal("102"),Instant.EPOCH.plusSeconds(1800)));
    var result=optimizer.evaluate(data,new TradingWindow(30,3,new BigDecimal("5"),BigDecimal.ONE));
    assertEquals(1,result.purchases());
    assertEquals(1,result.openPurchases());
  }

  @Test void noHistoryOrInsufficientSamplesProduceNoProfit() {
    assertEquals(0,optimizer.evaluate(List.of(),window).purchases());
    assertEquals(0,optimizer.evaluate(history("100","101","102"),window).purchases());
    var saved=new ArrayList<String>();
    optimizer.optimize(Map.of(),(ticker,result)->saved.add(ticker));
    assertTrue(saved.isEmpty());
  }
}
