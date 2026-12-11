package ch.admin.bit.jeap.deploymentlog.docgen;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class DocServiceLinksTest {

    private static final String DETAILS_URL_PREFIX = "https://doc.example.com/site/deployments/deployment/?id=";

    private static DocServiceLinks links(String siteUrl) {
        DocServiceProperties properties = new DocServiceProperties();
        properties.setDetailsUrlPrefix(DETAILS_URL_PREFIX);
        properties.setSiteUrl(siteUrl);
        return new DocServiceLinks(properties);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "orders-api-PROD-41                                    | orders-api-PROD-41",
            "autorisaziun-scs-prod-2026-10-20T12:33:05.803431Z     | autorisaziun-scs-prod-2026-10-20T12%3A33%3A05.803431Z",
            "a&b                                                   | a%26b",
            "a#b                                                   | a%23b",
            "'a b'                                                 | a%20b",
            "a+b/c?d=e                                             | a%2Bb%2Fc%3Fd%3De",
            "Zürich_~.                                             | Z%C3%BCrich_~.",
    })
    void appendsTheExternalIdPercentEncodedAsAQueryValue(String externalId, String encoded) {
        assertThat(links("https://doc.example.com/site/deployments/").deploymentDetailsUrl(externalId))
                .isEqualTo(DETAILS_URL_PREFIX + encoded);
    }

    @Test
    void pointsAJiraIssueToItsPageBelowTheSiteUrl() {
        JiraIssueKey.Parsed key = JiraIssueKey.parse("JEAP-7758").orElseThrow();

        assertThat(links("https://doc.example.com/site/deployments/").jiraIssuePageUrl(key))
                .isEqualTo("https://doc.example.com/site/deployments/changes/jeap/jeap-7758/");
    }

    @Test
    void addsTheTrailingSlashOfTheSiteUrl() {
        JiraIssueKey.Parsed key = JiraIssueKey.parse("JEAP-1").orElseThrow();

        assertThat(links("https://doc.example.com/site/deployments").jiraIssuePageUrl(key))
                .isEqualTo("https://doc.example.com/site/deployments/changes/jeap/jeap-1/");
    }

    @Test
    void slugsAProjectKeyWithAnUnderscoreAsTheDocServiceDoes() {
        JiraIssueKey.Parsed key = JiraIssueKey.parse("MY_PROJ-12").orElseThrow();

        assertThat(links("https://doc.example.com/site/deployments/").jiraIssuePageUrl(key))
                .isEqualTo("https://doc.example.com/site/deployments/changes/my-proj/my-proj-12/");
    }

    @ParameterizedTest
    @CsvSource({
            "JEAP, jeap",
            "JEAP-12, jeap-12",
            "MY__PROJ-3, my-proj-3",
            "_X_-1, x-1",
            "Zürich, zurich",
    })
    void slugs(String name, String slug) {
        assertThat(DocServiceLinks.slug(name)).isEqualTo(slug);
    }
}
