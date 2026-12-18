package com.localinvoice.intake;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Runs the worker in the background. Tests turn this off and call the worker themselves. */
@Configuration
@EnableScheduling
@ConditionalOnProperty("app.worker.enabled")
class JobSchedule {

    private static final Logger log = LoggerFactory.getLogger(JobSchedule.class);

    private final JobQueue queue;
    private final JobWorker worker;
    private boolean recovered;

    JobSchedule(JobQueue queue, JobWorker worker) {
        this.queue = queue;
        this.worker = worker;
    }

    @Scheduled(fixedDelay = 1000)
    void run() {
        if (!recovered) {
            int count = queue.recoverInterrupted();
            recovered = true;
            if (count > 0) {
                log.info("Resuming {} interrupted document(s)", count);
            }
        }
        worker.processDueJobs();
    }
}
