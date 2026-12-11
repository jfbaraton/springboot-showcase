package com.showcase;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class OptimizerProgress {
  private final JdbcTemplate db;
  private final TransactionTemplate transaction;

  /** Commit progress separately so browsers can observe a run before its results commit. */
  OptimizerProgress(JdbcTemplate db, PlatformTransactionManager manager) {
    this.db = db;
    transaction = new TransactionTemplate(manager);
    transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  /** Publish bounded progress updates without exposing partially written optimization results. */
  void update(long execution, String phase, String ticker, long completed, long total, long tickers, long observations) {
    transaction.executeWithoutResult(status -> db.update("INSERT INTO window_optimizer_progress(execution_id,phase,ticker,completed,total,ticker_count,observation_count) VALUES (?,?,?,?,?,?,?) ON CONFLICT(execution_id) DO UPDATE SET phase=EXCLUDED.phase,ticker=EXCLUDED.ticker,completed=EXCLUDED.completed,total=EXCLUDED.total,ticker_count=EXCLUDED.ticker_count,observation_count=EXCLUDED.observation_count,updated_at=CURRENT_TIMESTAMP",
        execution,phase,ticker,completed,total,tickers,observations));
  }
}
