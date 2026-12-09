package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Wiring of the docs API, and the check that the instance can actually authorize it.
 * <p>
 * The API is always active - it is part of what the deployment log is, not a feature an instance opts into. It is
 * served by the resource server chain of the jEAP security starter, which only exists with a configured issuer, and
 * authorized with a semantic role, which the starter only supports with a configured system name. Without either,
 * every request would fail at runtime, so the instance is stopped here instead: a configuration error belongs in the
 * deployment, not in the first request.
 * <p>
 * Documented with the "OIDC" security scheme that {@code jeap-spring-boot-swagger}'s {@code SwaggerOauthConfiguration}
 * auto-configures from the same issuer property - the same scheme governance's and archrepo's docs API use - rather
 * than a docs-API-specific bearer scheme.
 */
@Configuration
class DocsApiConfiguration {

    static final String SECURITY_SCHEME = "OIDC";

    static final String SYSTEM_NAME_PROPERTY = "jeap.security.oauth2.resourceserver.system-name";
    static final String ISSUER_PROPERTY = "jeap.security.oauth2.resourceserver.authorization-server.issuer";

    DocsApiConfiguration(@Value("${" + SYSTEM_NAME_PROPERTY + ":}") String systemName,
                         @Value("${" + ISSUER_PROPERTY + ":}") String issuer) {
        List<String> missing = new ArrayList<>();
        if (!StringUtils.hasText(systemName)) {
            missing.add(SYSTEM_NAME_PROPERTY);
        }
        if (!StringUtils.hasText(issuer)) {
            missing.add(ISSUER_PROPERTY);
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException(("%s not set. The docs API (/docs-api) is served by the OAuth2 resource " +
                    "server of the jEAP security starter, which needs the issuer, and authorizes every resource with " +
                    "the semantic role deployment-documentation / read, which needs the system name. Configure both.")
                    .formatted(String.join(" and ", missing)));
        }
    }

    /**
     * Static, so that the group does not need an instance of this class: with the actuator on a port of its own,
     * springdoc fetches every {@link GroupedOpenApi} in a bean factory post-processor, before constructor injection is
     * available, and this class has no default constructor.
     */
    @Bean
    static GroupedOpenApi docsApi() {
        return GroupedOpenApi.builder()
                .group("DeploymentLog-Service-Docs-API")
                .pathsToMatch(DocsApiPaths.DOCS_API + "/**")
                .packagesToScan(DocsApiConfiguration.class.getPackageName())
                .build();
    }
}
