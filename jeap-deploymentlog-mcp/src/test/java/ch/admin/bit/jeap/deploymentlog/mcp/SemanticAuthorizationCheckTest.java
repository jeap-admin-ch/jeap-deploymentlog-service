package ch.admin.bit.jeap.deploymentlog.mcp;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SemanticAuthorizationCheckTest {

    @Test
    void passes_ifASystemNameIsConfigured() {
        MockEnvironment environment = new MockEnvironment().withProperty(SemanticAuthorizationCheck.SYSTEM_NAME_PROPERTY, "jme");

        assertThatCode(() -> SemanticAuthorizationCheck.verify(environment)).doesNotThrowAnyException();
    }

    @Test
    void failsTheStartup_withoutASystemName() {
        assertThatThrownBy(() -> SemanticAuthorizationCheck.verify(new MockEnvironment()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(SemanticAuthorizationCheck.SYSTEM_NAME_PROPERTY)
                .hasMessageContaining("_@deployment_#read");
        assertThatThrownBy(() -> SemanticAuthorizationCheck.verify(
                new MockEnvironment().withProperty(SemanticAuthorizationCheck.SYSTEM_NAME_PROPERTY, " ")))
                .isInstanceOf(IllegalStateException.class);
    }
}
