package com.showcase;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration("windowOptimizerConfiguration")
class WindowOptimizerJob {
  /** Keep expensive historical runs off HTTP and live-bot threads; allow one run per instance. */
  @Bean
  ThreadPoolTaskExecutor optimizerExecutor() {
    var executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(1);
    executor.setMaxPoolSize(1);
    executor.setQueueCapacity(0);
    executor.setThreadNamePrefix("window-optimizer-");
    return executor;
  }

  /** Replay the complete EUR history snapshot and atomically publish all positive summaries. */
  @Bean
  Job windowOptimizerJob(JobRepository repository, PlatformTransactionManager transactions, JdbcTemplate db, OptimizerProgress progress) {
    var step = new StepBuilder("optimizeTradingWindows", repository).tasklet((contribution, context) -> {
      long execution = contribution.getStepExecution().getJobExecutionId();
      progress.update(execution,"READING","",0,0,0,0);
      var snapshot = Timestamp.from(Instant.now());
      var histories = new LinkedHashMap<String, List<TradingWindow.Sample>>();
      db.query("SELECT symbol,price,observed_at FROM stock_price_history WHERE currency='EUR' AND observed_at<=? ORDER BY symbol,observed_at,id",
          (org.springframework.jdbc.core.RowCallbackHandler) rs -> histories.computeIfAbsent(rs.getString(1), ignored -> new ArrayList<>())
              .add(new TradingWindow.Sample(rs.getBigDecimal(2), rs.getTimestamp(3).toInstant())), snapshot);
      long observations = histories.values().stream().mapToLong(List::size).sum();
      db.update("INSERT INTO window_optimizer_run(execution_id,snapshot_at,ticker_count,observation_count) VALUES (?,?,?,?)", execution,snapshot,histories.size(),observations);
      var pending = new ArrayList<Object[]>();
      var optimizer = new WindowOptimizer();
      long[] lastUpdate = {0};
      String[] lastPhase = {""}, lastTicker = {""};
      optimizer.optimize(histories, (ticker,result) -> {
        var w = result.window();
        pending.add(new Object[]{execution,ticker,w.purchaseThresholdMinimumIncreaseTime(),w.purchaseThresholdMinimumSamples(),
            w.saleMinimumIncreaseProcent(),w.saleMaximumDecreaseProcent(),result.purchases(),result.sales(),result.openPurchases(),
            result.realizedGainEur(),result.finalGainEur(),result.gainPercent(),result.averageHotnessPercent()});
        if (pending.size() >= 500) flush(db,pending);
      }, (phase,ticker,completed,total) -> {
        long now = System.nanoTime();
        if (completed == total || !phase.equals(lastPhase[0]) || !ticker.equals(lastTicker[0]) || now-lastUpdate[0] >= 1_000_000_000L) {
          progress.update(execution,phase,ticker,completed,total,histories.size(),observations);
          lastUpdate[0]=now;
          lastPhase[0]=phase;
          lastTicker[0]=ticker;
        }
      });
      flush(db,pending);
      for (String ticker : histories.keySet())
        db.update("INSERT INTO window_optimizer_ticker(execution_id,ticker,positive_combinations,best_final_gain_eur) SELECT ?,?,COUNT(*),MAX(final_gain_eur) FROM window_optimizer_result WHERE execution_id=? AND ticker=?",execution,ticker,execution,ticker);
      db.update("INSERT INTO window_optimizer_ticker(execution_id,ticker,positive_combinations,best_final_gain_eur) SELECT ?, '*',COUNT(*),MAX(final_gain_eur) FROM window_optimizer_result WHERE execution_id=? AND ticker='*'",execution,execution);
      contribution.incrementReadCount();
      return RepeatStatus.FINISHED;
    },transactions).build();
    return new JobBuilder("windowOptimizer",repository).start(step).build();
  }

  /** Batch inserts keep result persistence bounded while preserving every profitable combination. */
  private static void flush(JdbcTemplate db, List<Object[]> rows) {
    if (rows.isEmpty()) return;
    db.batchUpdate("INSERT INTO window_optimizer_result(execution_id,ticker,increase_minutes,minimum_samples,minimum_gain,trailing_decrease,purchases,sales,open_purchases,realized_gain_eur,final_gain_eur,gain_percent,average_hotness_percent) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",rows);
    rows.clear();
  }
}
