package com.showcase;

import org.junit.jupiter.api.Test;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class WindowOptimizerConfigurationTest {
  @Test void registersConfigurationAndJobWithoutOverridingBeans() {
    try (var context = new AnnotationConfigApplicationContext()) {
      context.setAllowBeanDefinitionOverriding(false);
      context.registerBean(JobRepository.class, () -> mock(JobRepository.class));
      context.registerBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class));
      context.registerBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class));
      context.register(OptimizerProgress.class, WindowOptimizerJob.class);
      context.refresh();
      assertInstanceOf(WindowOptimizerJob.class,context.getBean("windowOptimizerConfiguration"));
      assertEquals("windowOptimizer",context.getBean("windowOptimizerJob",Job.class).getName());
    }
  }
}
