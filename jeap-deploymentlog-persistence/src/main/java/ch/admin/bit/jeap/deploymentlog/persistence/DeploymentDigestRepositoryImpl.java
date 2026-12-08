package ch.admin.bit.jeap.deploymentlog.persistence;

import ch.admin.bit.jeap.deploymentlog.domain.DeploymentDigestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
class DeploymentDigestRepositoryImpl implements DeploymentDigestRepository {

    private static final int STATE_ID = 1;

    private final JdbcTemplate jdbc;

    @Override
    public Optional<LocalDate> saveDeploymentDigest(UUID deploymentId, LocalDate day, String externalId,
                                                    String digest) {
        Optional<LocalDate> previousDay = jdbc.query("select deployment_day from docs_deployment_digest where deployment_id = ?",
                        (rs, row) -> rs.getObject(1, LocalDate.class), deploymentId)
                .stream().findFirst();
        jdbc.update("delete from docs_deployment_digest where deployment_id = ?", deploymentId);
        // last_modified copied in SQL, so that the comparison on start is between values of the same column type
        jdbc.update("""
                        insert into docs_deployment_digest
                            (deployment_id, deployment_day, external_id, digest, deployment_last_modified)
                        select ?, ?, ?, ?, d.last_modified from deployment d where d.id = ?
                        """,
                deploymentId, day, externalId, digest, deploymentId);
        return previousDay;
    }

    @Override
    public List<String> findDeploymentDigestsOfDay(LocalDate day) {
        // Ordered by the deployment's own columns, as the day is read: the same order also when the clocks go back
        return jdbc.queryForList("""
                select g.digest from docs_deployment_digest g join deployment d on d.id = g.deployment_id
                where g.deployment_day = ? order by d.started_at, d.external_id
                """, String.class, day);
    }

    @Override
    public void saveDayDigest(LocalDate day, int deployments, String digest) {
        if (jdbc.update("update docs_deployment_day set deployments = ?, digest = ? where deployment_day = ?",
                deployments, digest, day) == 0) {
            jdbc.update("insert into docs_deployment_day (deployment_day, deployments, digest) values (?, ?, ?)",
                    day, deployments, digest);
        }
    }

    @Override
    public void deleteDay(LocalDate day) {
        jdbc.update("delete from docs_deployment_day where deployment_day = ?", day);
    }

    @Override
    public List<DeploymentDayDigest> findDays(LocalDate from) {
        if (from == null) {
            return jdbc.query("select deployment_day, deployments, digest from docs_deployment_day order by deployment_day",
                    DeploymentDigestRepositoryImpl::dayDigest);
        }
        return jdbc.query("select deployment_day, deployments, digest from docs_deployment_day where deployment_day >= ? order by deployment_day",
                DeploymentDigestRepositoryImpl::dayDigest, from);
    }

    @Override
    public DigestState findDigestState() {
        return jdbc.queryForObject("select payload_version, fingerprint from docs_digest_state where id = ?",
                DeploymentDigestRepositoryImpl::digestState, STATE_ID);
    }

    @Override
    public DigestState lockDigestState() {
        return jdbc.queryForObject("select payload_version, fingerprint from docs_digest_state where id = ? for update",
                DeploymentDigestRepositoryImpl::digestState, STATE_ID);
    }

    @Override
    public void saveDigestState(DigestState state) {
        // The row is seeded by the migration: never inserted, so concurrent starts cannot collide on it
        jdbc.update("update docs_digest_state set payload_version = ?, fingerprint = ? where id = ?",
                state.payloadVersion(), state.fingerprint(), STATE_ID);
    }

    @Override
    public void queueDeployments(Collection<UUID> deploymentIds) {
        jdbc.batchUpdate("insert into docs_digest_pending (deployment_id) values (?)",
                deploymentIds.stream().map(id -> new Object[]{id}).toList());
    }

    @Override
    public void queueSystems(Collection<UUID> systemIds) {
        jdbc.batchUpdate("insert into docs_digest_pending (system_id) values (?)",
                systemIds.stream().map(id -> new Object[]{id}).toList());
    }

    @Override
    public void queueDays(Collection<LocalDate> days) {
        jdbc.batchUpdate("insert into docs_digest_pending (deployment_day) values (?)",
                days.stream().map(day -> new Object[]{day}).toList());
    }

    @Override
    public void queueAllDeployments() {
        // Several instances starting at once queue each deployment only once
        jdbc.update("""
                insert into docs_digest_pending (deployment_id)
                select d.id from deployment d
                where not exists (select 1 from docs_digest_pending p where p.deployment_id = d.id)
                """);
    }

    @Override
    public void queueDeploymentsWithoutCurrentDigest() {
        jdbc.update("""
                insert into docs_digest_pending (deployment_id)
                select d.id from deployment d
                left join docs_deployment_digest g on g.deployment_id = d.id
                where (g.deployment_id is null or g.deployment_last_modified <> d.last_modified)
                and not exists (select 1 from docs_digest_pending p where p.deployment_id = d.id)
                """);
    }

    @Override
    public void queueAllDays() {
        jdbc.update("insert into docs_digest_pending (deployment_day) select deployment_day from docs_deployment_day");
    }

    @Override
    public void queueDaysWithoutCurrentDigest() {
        jdbc.update("""
                insert into docs_digest_pending (deployment_day)
                select y.deployment_day from docs_deployment_day y
                where y.deployments <> (select count(*) from docs_deployment_digest g where g.deployment_day = y.deployment_day)
                """);
    }

    @Override
    public void resetAttempts() {
        jdbc.update("update docs_digest_pending set attempts = 0, next_attempt_at = null where attempts > 0");
    }

    @Override
    public List<PendingDigest> findDue(int limit, int maxAttempts, Instant now) {
        return jdbc.query("""
                        select id, deployment_id, system_id, deployment_day, attempts from docs_digest_pending
                        where attempts < ? and (next_attempt_at is null or next_attempt_at <= ?) order by id limit ?
                        """,
                DeploymentDigestRepositoryImpl::pendingDigest, maxAttempts, OffsetDateTime.ofInstant(now, ZoneOffset.UTC), limit);
    }

    @Override
    public void deletePending(Collection<Long> ids) {
        jdbc.batchUpdate("delete from docs_digest_pending where id = ?",
                ids.stream().map(id -> new Object[]{id}).toList());
    }


    @Override
    public int recordFailedAttempt(long id, Instant nextAttemptAt) {
        jdbc.update("update docs_digest_pending set attempts = attempts + 1, next_attempt_at = ? where id = ?",
                OffsetDateTime.ofInstant(nextAttemptAt, ZoneOffset.UTC), id);
        List<Integer> attempts = jdbc.queryForList("select attempts from docs_digest_pending where id = ?",
                Integer.class, id);
        return attempts.isEmpty() ? 0 : attempts.getFirst();
    }

    private static PendingDigest pendingDigest(ResultSet rs, int row) throws SQLException {
        return new PendingDigest(rs.getLong("id"), rs.getObject("deployment_id", UUID.class),
                rs.getObject("system_id", UUID.class), rs.getObject("deployment_day", LocalDate.class),
                rs.getInt("attempts"));
    }

    private static DigestState digestState(ResultSet rs, int row) throws SQLException {
        return new DigestState(rs.getInt("payload_version"), rs.getString("fingerprint"));
    }

    private static DeploymentDayDigest dayDigest(ResultSet rs, int row) throws SQLException {
        return new DeploymentDayDigest(rs.getObject("deployment_day", LocalDate.class), rs.getInt("deployments"),
                rs.getString("digest"));
    }
}
