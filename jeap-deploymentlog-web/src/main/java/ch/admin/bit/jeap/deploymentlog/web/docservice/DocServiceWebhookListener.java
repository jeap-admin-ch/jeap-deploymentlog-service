package ch.admin.bit.jeap.deploymentlog.web.docservice;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentRecordedEvent;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.RecordedDeploymentReader;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.core.task.TaskExecutor;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Clock;
import java.time.OffsetDateTime;

import static net.logstash.logback.argument.StructuredArguments.value;

/**
 * Calls the Doc Service's webhook once a deployment's start, an undeployment or a final state has been recorded:
 * after the recording transaction has committed, and on a thread of its own, outside the request. Neither a slow nor
 * a failing call affects the recording.
 */
@RequiredArgsConstructor
@Slf4j
class DocServiceWebhookListener implements DisposableBean {

    private final RecordedDeploymentReader reader;
    private final DocServiceWebhookClient client;
    private final TaskExecutor executor;
    private final Clock clock;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    void onDeploymentRecorded(DeploymentRecordedEvent event) {
        OffsetDateTime occurredAt = OffsetDateTime.now(clock);
        try {
            executor.execute(() -> notifyDocService(event, occurredAt));
        } catch (Exception e) {
            log.warn("Could not schedule the Doc Service notification of deployment {}: {}",
                    value("deploymentId", event.deploymentId()), e.getMessage());
        }
    }

    private void notifyDocService(DeploymentRecordedEvent event, OffsetDateTime occurredAt) {
        try {
            reader.read(event.deploymentId()).ifPresentOrElse(
                    recorded -> client.notify(DocServiceWebhookPayload.of(event, recorded, occurredAt)),
                    () -> log.info("Deployment {} no longer exists; not notifying the Doc Service",
                            value("deploymentId", event.deploymentId())));
        } catch (Exception e) {
            log.warn("Could not read deployment {} for the Doc Service notification: {}. Its scheduled import "
                    + "catches up.", value("deploymentId", event.deploymentId()), e.getMessage());
        }
    }

    /**
     * Shuts down the executor, which is not a bean of its own.
     */
    @Override
    public void destroy() throws Exception {
        if (executor instanceof DisposableBean disposable) {
            disposable.destroy();
        }
    }
}
