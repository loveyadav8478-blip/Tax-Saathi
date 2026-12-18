package com.localinvoice.intake;

import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Processes queued documents one at a time, because the GPU holds only one model. */
@Component
public class JobWorker {

    private static final Logger log = LoggerFactory.getLogger(JobWorker.class);

    private final JobQueue queue;
    private final DocumentProcessor processor;
    private final FileStore fileStore;

    public JobWorker(JobQueue queue, DocumentProcessor processor, FileStore fileStore) {
        this.queue = queue;
        this.processor = processor;
        this.fileStore = fileStore;
    }

    /** Returns when no job is due. */
    public void processDueJobs() {
        while (!Thread.currentThread().isInterrupted()) {
            Optional<JobQueue.Job> job = queue.claimNext();
            if (job.isEmpty()) {
                return;
            }
            process(job.get());
        }
    }

    private void process(JobQueue.Job job) {
        DocumentProcessor.Result result;
        try {
            result = processor.process(job.clientId(), job.documentId(), fileStore.locate(job.storagePath()));
            queue.complete(job, result);
        } catch (Exception e) {
            // Any failure belongs to this one file. The rest of the batch must go on.
            log.warn("Document {} failed on attempt {}", job.documentId(), job.attempts(), e);
            queue.fail(job, e.getMessage() == null ? e.toString() : e.getMessage());
            return;
        }
        log.info("Document {} is {}", job.documentId(), result.status());
    }
}
