package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocsApiConfigurationTest {

    private static final String ISSUER = "https://auth.example.com/realms/jme";

    @Test
    void systemNameAndIssuer_areAccepted() {
        assertThatCode(() -> new DocsApiConfiguration("jme", ISSUER)).doesNotThrowAnyException();
    }

    @Test
    void withoutSystemName_theInstanceDoesNotStart() {
        assertThatThrownBy(() -> new DocsApiConfiguration(" ", ISSUER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith(DocsApiConfiguration.SYSTEM_NAME_PROPERTY + " not set");
    }

    @Test
    void withoutIssuer_theInstanceDoesNotStart() {
        assertThatThrownBy(() -> new DocsApiConfiguration("jme", ""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith(DocsApiConfiguration.ISSUER_PROPERTY + " not set");
    }

    @Test
    void withoutBoth_bothAreNamed() {
        assertThatThrownBy(() -> new DocsApiConfiguration("", ""))
                .hasMessageStartingWith(DocsApiConfiguration.SYSTEM_NAME_PROPERTY + " and "
                                        + DocsApiConfiguration.ISSUER_PROPERTY + " not set");
    }
}
