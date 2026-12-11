package ch.admin.bit.jeap.deploymentlog.web.docservice;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentRecordedEvent;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.RecordedDeploymentReader.RecordedDeployment;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * The body of the call to the Doc Service's deployment-log webhook. It names what changed, so that the Doc Service
 * reads only that from the docs API; the deployment itself is not embedded. The field names are part of the contract
 * with the Doc Service.
 *
 * @param eventId             unique per call, so that the Doc Service can ignore a repeated delivery
 * @param type                {@code deployment-started}, {@code undeployment-started} or {@code deployment-finished}
 * @param occurredAt          when the Deployment Log Service recorded the event
 * @param currentStateChanged whether what is deployed changed: for an undeployment and a successful deployment
 */
record DocServiceWebhookPayload(UUID eventId, String type, OffsetDateTime occurredAt, Deployment deployment,
                                String system, String component, String environment, List<String> jiraIssueKeys,
                                boolean currentStateChanged) {

    static final String DEPLOYMENT_STARTED = "deployment-started";
    static final String UNDEPLOYMENT_STARTED = "undeployment-started";
    static final String DEPLOYMENT_FINISHED = "deployment-finished";

    /**
     * @param etag the entity tag of {@code deployments/{externalId}} after the event, unquoted
     * @param day  the deployment day, as an ISO date
     */
    record Deployment(String externalId, String etag, String day) {
    }

    static DocServiceWebhookPayload of(DeploymentRecordedEvent event, RecordedDeployment recorded,
                                       OffsetDateTime occurredAt) {
        return new DocServiceWebhookPayload(UUID.randomUUID(), typeOf(event.type()), occurredAt,
                new Deployment(recorded.externalId(), recorded.etag(), recorded.day().toString()),
                recorded.system(), recorded.component(), recorded.environment(), recorded.jiraIssueKeys(),
                event.currentStateChanged());
    }

    private static String typeOf(DeploymentRecordedEvent.Type type) {
        return switch (type) {
            case STARTED -> DEPLOYMENT_STARTED;
            case UNDEPLOYMENT_STARTED -> UNDEPLOYMENT_STARTED;
            case FINISHED -> DEPLOYMENT_FINISHED;
        };
    }
}
