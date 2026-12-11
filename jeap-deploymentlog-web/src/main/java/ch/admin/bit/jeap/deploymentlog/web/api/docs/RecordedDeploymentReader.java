package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentRepository;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.DeploymentPayloadDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraIssueRefDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads a deployment just recorded as the docs API delivers it, for the Doc Service's webhook: the call names the
 * deployment's entity tag and day, so that the Doc Service reads only what changed.
 */
@Component
@RequiredArgsConstructor
public class RecordedDeploymentReader {

    private final DeploymentRepository deploymentRepository;
    private final DeploymentDigests digests;

    /**
     * Reads on the primary, not on the read replica: right after the commit, the replica may still hold the previous
     * version of the deployment, and the webhook would name an entity tag the deployment no longer has.
     *
     * @return the deployment as {@code deployments/{externalId}} delivers it now, empty if it no longer exists
     */
    @Transactional(readOnly = true)
    public Optional<RecordedDeployment> read(UUID deploymentId) {
        return deploymentRepository.findById(deploymentId).map(deployment -> {
            DeploymentPayloadDto payload = digests.payloadWithEtag(deployment);
            List<String> jiraIssueKeys = payload.changelog() == null ? List.of()
                    : payload.changelog().jiraIssues().stream().map(JiraIssueRefDto::key).toList();
            return new RecordedDeployment(payload.externalId(), payload.etag(),
                    DeploymentDigests.dayOf(deployment.getStartedAt()), payload.system(), payload.component(),
                    payload.environment(), jiraIssueKeys);
        });
    }

    /**
     * @param etag the entity tag of {@code deployments/{externalId}}, unquoted, as the docs API bodies list it
     * @param day  the deployment day it is listed in, {@code deployment-days/{day}}
     */
    public record RecordedDeployment(String externalId, String etag, LocalDate day, String system, String component,
                                     String environment, List<String> jiraIssueKeys) {
    }
}
