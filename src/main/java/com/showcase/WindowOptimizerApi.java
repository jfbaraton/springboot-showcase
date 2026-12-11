package com.showcase;

import java.util.List;
import java.util.Map;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/window-optimizer")
class WindowOptimizerApi {
  private final TaskExecutorJobLauncher launcher;
  private final Job job;
  private final JobExplorer explorer;
  private final JdbcTemplate db;

  /** Give optimization its own asynchronous launcher while live bots retain their launcher. */
  WindowOptimizerApi(JobRepository repository, @Qualifier("optimizerExecutor") ThreadPoolTaskExecutor executor,
      @Qualifier("windowOptimizerJob") Job job, JobExplorer explorer, JdbcTemplate db) throws Exception {
    launcher = new TaskExecutorJobLauncher();
    launcher.setJobRepository(repository);
    launcher.setTaskExecutor(executor);
    launcher.afterPropertiesSet();
    this.job=job;
    this.explorer=explorer;
    this.db=db;
  }

  /** Discover recent runs so customers can resume monitoring or inspect previous results. */
  @GetMapping
  List<Map<String,Object>> runs(@AuthenticationPrincipal OidcUser user) {
    customer(user);
    return explorer.getJobInstances("windowOptimizer",0,10).stream()
        .flatMap(instance -> explorer.getJobExecutions(instance).stream())
        .sorted(java.util.Comparator.comparing(org.springframework.batch.core.JobExecution::getId).reversed())
        .limit(10).map(execution -> Map.<String,Object>of("executionId",execution.getId(),
            "status",execution.getStatus().name(),"createdAt",execution.getCreateTime()==null ? "" : execution.getCreateTime().toString())).toList();
  }

  /** Start an explicit historical analysis; no robot accounts or trading ledgers are modified. */
  @PostMapping
  @ResponseStatus(HttpStatus.ACCEPTED)
  Map<String,Object> start(@AuthenticationPrincipal OidcUser user) throws Exception {
    customer(user);
    var execution = launcher.run(job,new JobParametersBuilder().addString("run",java.util.UUID.randomUUID().toString()).toJobParameters());
    return Map.of("executionId",execution.getId(),"status",execution.getStatus().name());
  }

  /** Poll job status and discover history coverage before requesting completed summaries. */
  @GetMapping("/{id}")
  Map<String,Object> status(@AuthenticationPrincipal OidcUser user,@PathVariable long id) {
    customer(user);
    var execution = execution(id);
    return Map.of("executionId",id,"status",execution.getStatus().name(),"exitCode",execution.getExitStatus().getExitCode(),
        "progress",db.queryForList("SELECT * FROM window_optimizer_progress WHERE execution_id=?",id),
        "history",db.queryForList("SELECT snapshot_at,ticker_count,observation_count FROM window_optimizer_run WHERE execution_id=?",id));
  }

  /** Read every positive combination via pages; ticker '*' selects the combined summary. */
  @GetMapping("/{id}/results")
  List<Map<String,Object>> results(@AuthenticationPrincipal OidcUser user,@PathVariable long id,
      @RequestParam(defaultValue="*") String ticker,@RequestParam(defaultValue="100") int limit,@RequestParam(defaultValue="0") int offset) {
    customer(user);
    if (execution(id).getStatus()!=org.springframework.batch.core.BatchStatus.COMPLETED)
      throw new ResponseStatusException(HttpStatus.CONFLICT,"Results are available after successful completion");
    if(limit<1 || limit>500 || offset<0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Use limit 1-500 and a nonnegative offset");
    return db.queryForList("SELECT * FROM window_optimizer_result WHERE execution_id=? AND ticker=? ORDER BY final_gain_eur DESC,increase_minutes,minimum_gain,trailing_decrease LIMIT ? OFFSET ?",id,ticker,limit,offset);
  }

  /** List per-ticker result counts and best gains, including tickers with no positive settings. */
  @GetMapping("/{id}/tickers")
  List<Map<String,Object>> tickers(@AuthenticationPrincipal OidcUser user,@PathVariable long id) {
    customer(user);
    execution(id);
    return db.queryForList("SELECT ticker,positive_combinations,best_final_gain_eur FROM window_optimizer_ticker WHERE execution_id=? ORDER BY ticker",id);
  }

  /** Prevent unrelated batch job IDs from being exposed through the optimizer API. */
  private org.springframework.batch.core.JobExecution execution(long id) {
    var result=explorer.getJobExecution(id);
    if(result==null || !result.getJobInstance().getJobName().equals("windowOptimizer")) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    return result;
  }

  /** Restrict optimization controls to signed-in customers rather than robot credentials. */
  private void customer(OidcUser user) {
    if(user==null) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  }
}
