package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.*;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import org.junit.jupiter.api.Test;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class FoundDeploymentTest {

    private final Component service = new Component("service", new System("jme"));
    private final Environment ref = new Environment("REF");
    private final ZonedDateTime startedAt = ZonedDateTime.parse("2026-11-30T10:15:30+01:00[Europe/Zurich]");

    @Test
    void mapsWhatMakesTheDeploymentTraceable() {
        Deployment deployment = deployment(DeploymentSequence.NEW, Changelog.builder()
                .jiraIssueKeys(Set.of("JEAP-2", "JEAP-10", "ABC-1")).comparedToVersion("1.1.0").build());
        deployment.success(startedAt.plusMinutes(3), "ok");

        FoundDeployment found = FoundDeployment.of(deployment);

        assertThat(found).isEqualTo(new FoundDeployment("deployment-1", "jme", "service", "REF", "1.2.0",
                DeploymentState.SUCCESS, false, List.of(DeploymentType.CODE, DeploymentType.CONFIG),
                startedAt.toOffsetDateTime(), startedAt.plusMinutes(3).toOffsetDateTime(), "pipeline",
                List.of("ABC-1", "JEAP-10", "JEAP-2"), "1.1.0"));
    }

    @Test
    void runningUndeploymentWithoutChangelog() {
        FoundDeployment found = FoundDeployment.of(deployment(DeploymentSequence.UNDEPLOYED, null));

        assertThat(found.state()).isEqualTo(DeploymentState.STARTED);
        assertThat(found.undeployment()).isTrue();
        assertThat(found.endedAt()).isNull();
        assertThat(found.jiraIssueKeys()).isEmpty();
        assertThat(found.comparedToVersion()).isNull();
    }

    private Deployment deployment(DeploymentSequence sequence, Changelog changelog) {
        return Deployment.builder()
                .externalId("deployment-1")
                .startedAt(startedAt)
                .startedBy("pipeline")
                .environment(ref)
                .target(new DeploymentTarget("cf", "http://localhost/cf", "details"))
                .componentVersion(ComponentVersion.builder()
                        .versionName("1.2.0").taggedAt(startedAt).committedAt(startedAt)
                        .versionControlUrl("https://git.example/service").commitRef("abc123").publishedVersion(false)
                        .component(service)
                        .deploymentUnit(DeploymentUnit.builder().artifactRepositoryUrl("http://url")
                                .coordinates("org:service:1.2.0").type(DeploymentUnitType.DOCKER_IMAGE).build())
                        .build())
                .changelog(changelog)
                .deploymentTypes(Set.of(DeploymentType.CONFIG, DeploymentType.CODE))
                .sequence(sequence)
                .build();
    }
}
