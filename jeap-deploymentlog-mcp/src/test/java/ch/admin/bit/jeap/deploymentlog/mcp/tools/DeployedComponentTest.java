package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import ch.admin.bit.jeap.deploymentlog.domain.Component;
import ch.admin.bit.jeap.deploymentlog.domain.Environment;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import org.junit.jupiter.api.Test;

import java.time.ZonedDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class DeployedComponentTest {

    private final Component service = new Component("service", new System("jme"));
    private final Environment dev = new Environment("DEV");
    private final ZonedDateTime time = ZonedDateTime.parse("2026-11-30T10:15:30+01:00[Europe/Zurich]");

    @Test
    void deployed_hasVersionAndDeploymentTime() {
        DeployedComponent result = DeployedComponent.of(TestStates.deployed(service, dev, "1.2.3", "deployment-1", time));

        assertThat(result).isEqualTo(new DeployedComponent("jme", "service", "DEV", DeploymentStatus.DEPLOYED,
                "1.2.3", time.toOffsetDateTime(), null));
    }

    @Test
    void undeployed_hasNoVersion_butTheUndeploymentTime() {
        DeployedComponent result = DeployedComponent.of(TestStates.undeployed(service, dev, "undeployment-1", time));

        assertThat(result).isEqualTo(new DeployedComponent("jme", "service", "DEV", DeploymentStatus.UNDEPLOYED,
                null, null, time.toOffsetDateTime()));
    }

    @Test
    void notDeployed_hasNeitherVersionNorTimes() {
        assertThat(DeployedComponent.notDeployed("jme", "service", "REF")).isEqualTo(new DeployedComponent(
                "jme", "service", "REF", DeploymentStatus.NOT_DEPLOYED, null, null, null));
    }

    @Test
    void withoutFilteredFields_leavesOutTheSystem_andTheEnvironmentOnlyIfFiltered() {
        DeployedComponent component = DeployedComponent.of(TestStates.deployed(service, dev, "1.2.3", "deployment-1", time));

        assertThat(component.withoutFilteredFields(new ComponentFilters("jme", null, null)))
                .isEqualTo(new DeployedComponent(null, "service", "DEV", DeploymentStatus.DEPLOYED, "1.2.3", time.toOffsetDateTime(), null));
        assertThat(component.withoutFilteredFields(new ComponentFilters("jme", "DEV", true)))
                .isEqualTo(new DeployedComponent(null, "service", null, DeploymentStatus.DEPLOYED, "1.2.3", time.toOffsetDateTime(), null));
    }
}
