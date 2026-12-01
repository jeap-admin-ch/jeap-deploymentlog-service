package ch.admin.bit.jeap.deploymentlog.persistence;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class JiraIssueKeyIndexMigrationTest {

    @Test
    void normalizesTheKeysRecordedBeforeTheyWereNormalizedOnWrite_withoutCollisions() {
        var source = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=YEAR", "sa", "");
        Flyway.configure().dataSource(source).target("37").load().migrate();
        var jdbc = new JdbcTemplate(source);
        UUID first = changelog(jdbc);
        UUID second = changelog(jdbc);
        keys(jdbc, first,
                "JEAP-1",              // already normalized: kept
                " jeap-2 ",            // padded and lower case: normalized
                "JEAP-3", "jeap-3",    // normalized form stored as well: the variant is dropped
                "jeap-4", " JEAP-4",   // two variants without the normalized form: one survives
                "NOT A KEY");          // not a Jira key, but already normalized: kept as it is
        keys(jdbc, second, "jeap-3");  // the same key in another changelog is normalized independently

        Flyway.configure().dataSource(source).load().migrate();

        assertThat(keys(jdbc, first)).containsExactly("JEAP-1", "JEAP-2", "JEAP-3", "JEAP-4", "NOT A KEY");
        assertThat(keys(jdbc, second)).containsExactly("JEAP-3");
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.indexes
                where lower(index_name) in ('changelog_jira_issue_issue_key_idx', 'deployment_changelog_id_idx')
                """, Integer.class)).isEqualTo(2);
    }

    private static UUID changelog(JdbcTemplate jdbc) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into changelog(id, comment) values (?, 'changes')", id);
        return id;
    }

    private static void keys(JdbcTemplate jdbc, UUID changelog, String... keys) {
        for (String key : keys) {
            jdbc.update("insert into changelog_jira_issue(changelog, issue_key) values (?, ?)", changelog, key);
        }
    }

    private static List<String> keys(JdbcTemplate jdbc, UUID changelog) {
        return jdbc.queryForList("select issue_key from changelog_jira_issue where changelog = ? order by issue_key",
                String.class, changelog);
    }
}
