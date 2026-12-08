package ch.admin.bit.jeap.deploymentlog.persistence;

import ch.admin.bit.jeap.deploymentlog.domain.DocsIndexSnapshotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
class DocsIndexSnapshotRepositoryImpl implements DocsIndexSnapshotRepository {

    private final JdbcTemplate jdbc;

    @Override
    public Optional<IndexSnapshot> find(String indexName) {
        return jdbc.query("""
                        select fingerprint, entity_tag, body, computed_at from docs_index_snapshot
                        where index_name = ? and body is not null
                        """,
                (rs, row) -> new IndexSnapshot(rs.getString("fingerprint"), rs.getString("entity_tag"),
                        rs.getBytes("body"), rs.getTimestamp("computed_at").toInstant()),
                indexName).stream().findFirst();
    }

    @Override
    public void save(String indexName, IndexSnapshot snapshot) {
        jdbc.update("""
                        update docs_index_snapshot set fingerprint = ?, entity_tag = ?, body = ?, computed_at = ?
                        where index_name = ?
                        """,
                snapshot.fingerprint(), snapshot.entityTag(), snapshot.body(), Timestamp.from(snapshot.computedAt()),
                indexName);
    }
}
