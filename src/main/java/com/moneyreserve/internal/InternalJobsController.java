package com.moneyreserve.internal;

import com.moneyreserve.service.jobs.BillsDailyJob;
import com.moneyreserve.service.jobs.InsightsAggregateRefreshJob;
import com.moneyreserve.service.jobs.InsightsRetentionJob;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Runs a scheduled job on request, for hosts that sleep when idle (Cloud Run): Cloud Scheduler
 * calls {@code POST /internal/jobs/{name}} at the job's time. The job runs inside the request, so
 * the host keeps CPU for it, under the same database lock as the in-process timer would use.
 *
 * <p>Only Cloud Scheduler's own Google identity token is accepted ({@link InternalJobCaller}). An
 * unknown job and a refused caller both answer 404, so the route tells an outsider nothing.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "moneyreserve.internal-jobs", name = "enabled", havingValue = "true")
public class InternalJobsController {

  public static final String BASE_PATH = "/internal/jobs";

  private final InternalJobCaller caller;
  private final ObjectProvider<InsightsRetentionJob> retention;
  private final ObjectProvider<InsightsAggregateRefreshJob> aggregates;
  private final ObjectProvider<BillsDailyJob> bills;

  @PostMapping(BASE_PATH + "/{name}")
  public ResponseEntity<Map<String, Object>> run(
      @PathVariable String name,
      @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
    if (!caller.allowed(authorization)) {
      return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
    }
    Runnable job =
        switch (name) {
          case "retention" -> runner(retention.getIfAvailable(), InsightsRetentionJob::purgeExpired);
          case "aggregate-refresh" ->
              runner(aggregates.getIfAvailable(), InsightsAggregateRefreshJob::refresh);
          case "bills" -> runner(bills.getIfAvailable(), BillsDailyJob::run);
          default -> null;
        };
    if (job == null) {
      return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
    }
    long started = System.nanoTime();
    job.run();
    long ms = (System.nanoTime() - started) / 1_000_000;
    log.info("Internal job {} finished in {} ms", name, ms);
    return ResponseEntity.ok(Map.of("job", name, "durationMs", ms));
  }

  private static <T> Runnable runner(T bean, java.util.function.Consumer<T> body) {
    return bean == null ? null : () -> body.accept(bean);
  }
}
