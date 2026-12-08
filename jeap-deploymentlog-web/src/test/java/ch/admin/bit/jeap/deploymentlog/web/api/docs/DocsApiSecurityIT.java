package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpHeaders;

import java.util.stream.Stream;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Every resource of the docs API is behind the role {@code deployment-documentation} / {@code read}, and
 * {@code /api/**} keeps its HTTP basic authentication.
 */
class DocsApiSecurityIT extends DocsApiTestBase {

    static Stream<String> everyDocsApiRoute() {
        return Stream.of("/docs-api/environments", "/docs-api/systems", "/docs-api/systems/jme/current-state",
                "/docs-api/systems/jme/version-flows", "/docs-api/deployment-days", "/docs-api/deployment-days/2026-10-20",
                "/docs-api/deployments/no-such-deployment", "/docs-api/jira-projects",
                "/docs-api/jira-projects/NOSUCH/issues");
    }

    @ParameterizedTest(name = "{0} without a token is 401")
    @MethodSource("everyDocsApiRoute")
    void withoutAToken_isUnauthorized(String route) throws Exception {
        mockMvc.perform(get(route))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest(name = "{0} with an invalid token is 401")
    @MethodSource("everyDocsApiRoute")
    void withAnInvalidToken_isUnauthorized(String route) throws Exception {
        mockMvc.perform(get(route).header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest(name = "{0} with the basic credentials of /api/** is 401")
    @MethodSource("everyDocsApiRoute")
    void withTheBasicCredentialsOfTheRestApi_isUnauthorized(String route) throws Exception {
        mockMvc.perform(get(route).with(httpBasic("read", "secret")))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest(name = "{0} with a token without roles is 403")
    @MethodSource("everyDocsApiRoute")
    void withoutTheRole_isForbidden(String route) throws Exception {
        mockMvc.perform(get(route).with(authentication(tokenWithoutRoles())))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest(name = "{0} with deployment-documentation/write is 403")
    @MethodSource("everyDocsApiRoute")
    void withTheWrongOperation_isForbidden(String route) throws Exception {
        mockMvc.perform(get(route).with(authentication(tokenWithDocumentationWrite())))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest(name = "{0} with the role of another system is 403")
    @MethodSource("everyDocsApiRoute")
    void withTheRoleOfAnotherSystem_isForbidden(String route) throws Exception {
        mockMvc.perform(get(route).with(authentication(tokenOfAnotherSystem())))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest(name = "{0} with deployment-documentation/read passes")
    @MethodSource("everyDocsApiRoute")
    void withTheRole_isAuthorized(String route) throws Exception {
        // A resource naming a system, day or deployment may answer 404 on the test data; never 401, 403 or 5xx
        mockMvc.perform(get(route).with(authentication(tokenWithDocumentationRead())))
                .andExpect(result -> {
                    int status = result.getResponse().getStatus();
                    if (!(status == 200 || status == 404)) {
                        throw new AssertionError("Expected 200 or 404 for " + route + ", but was " + status);
                    }
                });
    }

    @Test
    void restApi_withBasicCredentials_isStillAuthorized() throws Exception {
        mockMvc.perform(get("/api/environment/DEV/components").with(httpBasic("read", "secret")))
                .andExpect(status().isOk());
    }

    @Test
    void restApi_withoutCredentials_isStillUnauthorized() throws Exception {
        mockMvc.perform(get("/api/environment/DEV/components"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void restApi_withTheDocsApiRole_isForbidden() throws Exception {
        mockMvc.perform(get("/api/environment/DEV/components").with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isForbidden());
    }
}
