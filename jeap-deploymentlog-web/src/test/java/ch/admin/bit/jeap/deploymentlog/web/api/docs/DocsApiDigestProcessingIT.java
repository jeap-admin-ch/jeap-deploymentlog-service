package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.Deployment;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentDigestRepository.DeploymentDayDigest;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentDigestRepository.DigestState;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentPayloadsChangedEvent;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DocsApiDigestProcessingIT extends DocsApiTestBase {

    private static final String ANOTHER_CONFIGURATION = "sha256:another-configuration";

    @MockitoSpyBean
    private DocsApiDtoFactory dtoFactory;
    @Autowired
    private DeploymentDigests digests;
    @Autowired
    private DeploymentDigestProcessor processor;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ApplicationEventPublisher eventPublisher;

    private static ZonedDateTime noonOf(LocalDate day) {
        return day.atTime(11, 0).atZone(ZoneOffset.UTC);
    }

    @Test
    void aFailingDigest_doesNotFailTheWrite_andIsRetriedByTheNextRun() throws Exception {
        LocalDate day = LocalDate.of(2032, 2, 1);
        AtomicBoolean failing = new AtomicBoolean(true);
        doAnswer(invocation -> {
            if (failing.get()) {
                throw new IllegalStateException("simulated failure");
            }
            return invocation.callRealMethod();
        }).when(dtoFactory).deployment(any(Deployment.class), any());

        // The write itself succeeds (the helper expects 2xx); the digest stays queued
        TestDeployment deployment = TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV", noonOf(day))
                .withState(DeploymentState.STARTED);
        recordDeploymentWithoutAwaiting(deployment);
        await().during(Duration.ofMillis(300)).atMost(Duration.ofSeconds(5))
                .until(() -> queuedDigests(Integer.MAX_VALUE) > 0);
        assertThat(storedDay(day)).isEmpty();

        failing.set(false);
        // The retry waits for its backoff
        await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(100))
                .until(() -> {
                    processor.processScheduled();
                    return storedDay(day).isPresent();
                });
    }

    @Test
    void aPermanentlyFailingDeployment_doesNotHoldUpTheQueue_andIsSetAsideUntilItIsRetried() throws Exception {
        LocalDate badDay = LocalDate.of(2032, 5, 1);
        LocalDate goodDay = LocalDate.of(2032, 5, 2);
        TestDeployment bad = TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV", noonOf(badDay))
                .withState(DeploymentState.STARTED);
        TestDeployment good = TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV", noonOf(goodDay))
                .withState(DeploymentState.STARTED);
        AtomicBoolean failing = new AtomicBoolean(true);
        doAnswer(invocation -> {
            Deployment deployment = invocation.getArgument(0);
            if (failing.get() && deployment.getExternalId().equals(bad.externalId())) {
                throw new IllegalStateException("simulated permanent failure");
            }
            return invocation.callRealMethod();
        }).when(dtoFactory).deployment(any(Deployment.class), any());

        recordDeploymentWithoutAwaiting(bad);
        recordDeploymentWithoutAwaiting(good);

        // The healthy deployment queued after the failing one gets its digest
        await().atMost(Duration.ofSeconds(30))
                .until(() -> storedDay(goodDay).isPresent());
        // The failing one is set aside after the maximum of failed runs, and no longer blocks the queue
        await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofMillis(200))
                .until(() -> {
                    processor.processScheduled();
                    return queuedDigests(DeploymentDigests.MAX_ATTEMPTS) == 0
                           && queuedDigests(Integer.MAX_VALUE) > 0;
                });
        assertThat(storedDay(badDay)).isEmpty();

        // The scheduled retry of the set aside entries gives it another chance, as the next start would
        failing.set(false);
        processor.retrySetAside();
        awaitDigests();
        assertThat(storedDay(badDay)).isPresent();
    }

    @Test
    void aChangePublishedOutsideATransaction_isQueuedAndProcessedAllTheSame() {
        LocalDate day = LocalDate.of(2032, 10, 1);
        // As if the day's last deployment had been deleted
        jdbcTemplate.update("insert into docs_deployment_day (deployment_day, deployments, digest) values (?, 1, 'x')",
                Date.valueOf(day));

        eventPublisher.publishEvent(DeploymentPayloadsChangedEvent.removed(Set.of(noonOf(day))));

        await().atMost(Duration.ofSeconds(30)).until(() -> storedDay(day).isEmpty());
    }

    @Test
    void concurrentDeployments_onTheSameDay_areAllCountedInItsTag() throws Exception {
        LocalDate day = LocalDate.of(2032, 3, 1);
        String system = uniqueName("System");
        int deployments = 8;
        // The system exists already, as for the pipelines of a running system (creating it concurrently is not safe)
        recordDeployment(TestDeployment.of(system, "service-0", "0.9.0", "DEV", noonOf(day).minusDays(1)));
        List<TestDeployment> recorded = new ArrayList<>();
        for (int index = 0; index < deployments; index++) {
            recorded.add(TestDeployment.of(system, "service-" + index, "1.0.0", "DEV", noonOf(day).plusMinutes(index)));
        }

        try (ExecutorService executor = Executors.newFixedThreadPool(deployments)) {
            List<Future<Object>> writes = recorded.stream()
                    .map(deployment -> executor.submit(() -> {
                        recordDeploymentWithoutAwaiting(deployment);
                        return null;
                    }))
                    .toList();
            for (Future<Object> write : writes) {
                write.get();
            }
        }
        awaitDigests();

        JsonNode dayPayload = objectMapper.readTree(mockMvc.perform(get("/docs-api/deployment-days/" + day)
                        .with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(dayPayload.get("deployments")).hasSize(deployments);
        List<String> etags = dayPayload.get("deployments").valueStream().map(entry -> entry.get("etag").asString())
                .toList();
        assertThat(storedDay(day).orElseThrow().digest()).isEqualTo(DeploymentDigests.dayEtag(etags));
        assertThat(storedDay(day).orElseThrow().deployments()).isEqualTo(deployments);
    }

    @Test
    void withoutTheStartupScan_aStartStillClaimsTheDigestsOfAnotherConfiguration_andQueuesEverything() throws Exception {
        LocalDate day = LocalDate.of(2032, 4, 2);
        TestDeployment deployment = TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV", noonOf(day));
        recordDeployment(deployment);
        int allDeployments = jdbcTemplate.queryForObject("select count(*) from deployment", Integer.class);

        // Without the scan, a deployment without digest stays unqueued while the stored state is this instance's
        jdbcTemplate.update("delete from docs_deployment_digest where external_id = ?", deployment.externalId());
        assertThat(digests.queueOutdated(false)).isFalse();
        assertThat(pendingCount()).isZero();

        // Digests of another configuration (or an older payload version) are claimed and recomputed all the same
        digestRepository.saveDigestState(new DigestState(DeploymentDigests.PAYLOAD_VERSION, ANOTHER_CONFIGURATION));
        assertThat(digests.queueOutdated(false)).isTrue();
        assertThat(pendingCount()).isEqualTo(allDeployments);
        assertThat(digestRepository.findDigestState())
                .isEqualTo(new DigestState(DeploymentDigests.PAYLOAD_VERSION, digests.fingerprint()));
        processor.processScheduled();
        awaitDigests();
    }

    @Test
    void anotherConfiguration_queuesEveryDeployment_otherwiseOnlyThoseWithoutDigest() throws Exception {
        LocalDate day = LocalDate.of(2032, 4, 1);
        TestDeployment deployment = TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV", noonOf(day));
        recordDeployment(deployment);
        int allDeployments = jdbcTemplate.queryForObject("select count(*) from deployment", Integer.class);

        digestRepository.saveDigestState(new DigestState(DeploymentDigests.PAYLOAD_VERSION, ANOTHER_CONFIGURATION));
        assertThat(digests.queueOutdated(true)).isTrue();
        assertThat(pendingCount()).isEqualTo(allDeployments);
        assertThat(digestRepository.findDigestState())
                .isEqualTo(new DigestState(DeploymentDigests.PAYLOAD_VERSION, digests.fingerprint()));
        // Another instance starting meanwhile queues nothing twice
        digestRepository.saveDigestState(new DigestState(DeploymentDigests.PAYLOAD_VERSION, ANOTHER_CONFIGURATION));
        assertThat(digests.queueOutdated(true)).isTrue();
        assertThat(pendingCount()).isEqualTo(allDeployments);
        processor.processScheduled();
        awaitDigests();

        // A deployment recorded by an instance without the docs API has no digest
        jdbcTemplate.update("delete from docs_deployment_digest where external_id = ?", deployment.externalId());
        assertThat(digests.queueOutdated(true)).isFalse();
        assertThat(pendingCount()).isEqualTo(1);
        processor.processScheduled();
        awaitDigests();
        assertThat(jdbcTemplate.queryForObject("select count(*) from docs_deployment_digest where external_id = ?",
                Integer.class, deployment.externalId())).isEqualTo(1);
    }

    @Test
    void digestsOfANewerPayloadVersion_areNeitherOverwrittenNorProcessed_whileTheDayIsReadLive() throws Exception {
        LocalDate day = LocalDate.of(2032, 6, 1);
        DigestState newer = new DigestState(DeploymentDigests.PAYLOAD_VERSION + 1, "sha256:newer-payload");
        digestRepository.saveDigestState(newer);
        try {
            TestDeployment deployment = TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV", noonOf(day))
                    .withState(DeploymentState.STARTED);
            recordDeploymentWithoutAwaiting(deployment);

            // An instance of the older version starting meanwhile leaves the newer digests' state alone
            assertThat(digests.queueOutdated(true)).isFalse();
            assertThat(digestRepository.findDigestState()).isEqualTo(newer);
            assertThat(digests.computesTheDigests()).isFalse();
            assertThat(digests.processBatch(10)).isFalse();
            processor.processScheduled();
            await().during(Duration.ofMillis(500)).atMost(Duration.ofSeconds(5))
                    .until(() -> queuedDigests(Integer.MAX_VALUE) > 0);
            assertThat(storedDay(day)).as("not processed").isEmpty();

            // The day is read live, under the tag of the deployments it delivers
            var response = mockMvc.perform(get("/docs-api/deployment-days/" + day)
                            .with(authentication(tokenWithDocumentationRead())))
                    .andExpect(status().isOk())
                    .andReturn().getResponse();
            JsonNode dayPayload = objectMapper.readTree(response.getContentAsString());
            assertThat(dayPayload.get("deployments")).hasSize(1);
            String deploymentEtag = dayPayload.get("deployments").get(0).get("etag").asString();
            assertThat(response.getHeader("ETag")).isEqualTo(quoted(DeploymentDigests.dayEtag(List.of(deploymentEtag))));

            // After a rollback, the recomputation job makes this instance's payload version the one computed for
            processor.recomputeAll();
            awaitDigests();
            assertThat(digestRepository.findDigestState())
                    .isEqualTo(new DigestState(DeploymentDigests.PAYLOAD_VERSION, digests.fingerprint()));
            assertThat(storedDay(day)).isPresent();
        } finally {
            digestRepository.saveDigestState(new DigestState(DeploymentDigests.PAYLOAD_VERSION, digests.fingerprint()));
        }
    }

    @Test
    void aDeploymentModifiedSinceItsDigest_isQueuedOnTheNextStart() throws Exception {
        LocalDate day = LocalDate.of(2032, 8, 1);
        TestDeployment deployment = TestDeployment.of(uniqueName("System"), "service", "1.0.0", "DEV", noonOf(day));
        recordDeployment(deployment);
        assertThat(digests.queueOutdated(true)).isFalse();
        assertThat(pendingOf(deployment)).as("its digest is current").isZero();

        // As if an instance of a version without the docs API had recorded the final state after the digest
        jdbcTemplate.update("update docs_deployment_digest set deployment_last_modified = ? where external_id = ?",
                Timestamp.valueOf("2000-01-01 00:00:00"), deployment.externalId());

        assertThat(digests.queueOutdated(true)).isFalse();
        assertThat(pendingOf(deployment)).isEqualTo(1);
        processor.processScheduled();
        awaitDigests();
        assertThat(digests.queueOutdated(true)).isFalse();
        assertThat(pendingOf(deployment)).isZero();
    }

    @Test
    void aDayWithoutDeployments_isNotFound() throws Exception {
        mockMvc.perform(get("/docs-api/deployment-days/2032-07-01").with(authentication(tokenWithDocumentationRead())))
                .andExpect(status().isNotFound());
    }

    @Test
    void daysWhoseDeploymentsWereDeletedUnnoticed_leaveTheIndex_onTheNextStartAndWithTheRecomputation() throws Exception {
        LocalDate startDay = LocalDate.of(2032, 9, 1);
        LocalDate recomputationDay = LocalDate.of(2032, 9, 2);
        // As if an instance of a version without the docs API had deleted all deployments of these days
        jdbcTemplate.update("insert into docs_deployment_day (deployment_day, deployments, digest) values (?, 1, 'x')",
                Date.valueOf(startDay));

        digests.queueOutdated(true);
        processor.processScheduled();
        awaitDigests();
        assertThat(storedDay(startDay)).isEmpty();

        jdbcTemplate.update("insert into docs_deployment_day (deployment_day, deployments, digest) values (?, 0, 'x')",
                Date.valueOf(recomputationDay));
        processor.recomputeAll();
        awaitDigests();
        assertThat(storedDay(recomputationDay)).isEmpty();
    }

    private Optional<DeploymentDayDigest> storedDay(LocalDate day) {
        return digestRepository.findDays(day).stream().filter(stored -> stored.day().equals(day)).findFirst();
    }

    private int pendingOf(TestDeployment deployment) {
        return jdbcTemplate.queryForObject("""
                select count(*) from docs_digest_pending p join deployment d on d.id = p.deployment_id
                where d.external_id = ?""", Integer.class, deployment.externalId());
    }

    /**
     * The queued deployments; a recomputation also queues the days.
     */
    private int pendingCount() {
        return jdbcTemplate.queryForObject("select count(*) from docs_digest_pending where deployment_id is not null",
                Integer.class);
    }
}
