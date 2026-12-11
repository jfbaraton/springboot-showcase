package com.showcase;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
@EnableScheduling
class BotBatch {
  /** Run durable bot evaluations in Spring Batch, isolating failures per robot transaction. */
  @Bean
  Job tradingBotJob(JobRepository repository, PlatformTransactionManager transactions, JdbcTemplate db, BotService service) {
    var step = new StepBuilder("evaluateTradingBots",repository)
        .tasklet((contribution,context) -> {
          for (Long id : db.queryForList("SELECT robot_id FROM trading_bot WHERE enabled=true ORDER BY robot_id",Long.class)) {
            try { service.tick(id); }
            catch (Exception e) { org.slf4j.LoggerFactory.getLogger(BotBatch.class).error("Bot {} evaluation failed; other bots continue",id,e); contribution.setExitStatus(new org.springframework.batch.core.ExitStatus("COMPLETED_WITH_ERRORS")); }
          }
          return RepeatStatus.FINISHED;
        },transactions).transactionAttribute(noTransaction()).build();
    return new JobBuilder("tradingBots",repository).start(step).build();
  }

  /** Let BotService commit each robot independently instead of one transaction for every bot. */
  private org.springframework.transaction.interceptor.DefaultTransactionAttribute noTransaction() {
    var attribute = new org.springframework.transaction.interceptor.DefaultTransactionAttribute();
    attribute.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_NOT_SUPPORTED);
    return attribute;
  }

  @Bean
  Runner tradingBotRunner(JobLauncher launcher, @org.springframework.beans.factory.annotation.Qualifier("tradingBotJob") Job tradingBotJob) { return new Runner(launcher,tradingBotJob); }

  static class Runner {
    private final JobLauncher launcher;
    private final Job job;
    Runner(JobLauncher launcher,Job job) { this.launcher=launcher; this.job=job; }
    /** Poll stored live/history observations every five seconds; persisted cursors prevent repeats. */
    @Scheduled(fixedDelay=5000,initialDelay=10000)
    public void run() throws Exception {
      launcher.run(job,new JobParametersBuilder().addString("run",java.util.UUID.randomUUID().toString()).toJobParameters());
    }
  }
}
