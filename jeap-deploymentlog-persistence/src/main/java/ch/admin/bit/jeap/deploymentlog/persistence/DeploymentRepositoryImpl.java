package ch.admin.bit.jeap.deploymentlog.persistence;

import ch.admin.bit.jeap.deploymentlog.domain.*;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Repository
@RequiredArgsConstructor
public class DeploymentRepositoryImpl implements DeploymentRepository {

    private static final String NAME = "name";
    public static final String COMPONENT = "component";
    public static final String ENVIRONMENT = "environment";
    public static final String SYSTEM = "system";

    private final JpaDeploymentRepository jpaDeploymentRepository;
    private final EntityManager entityManager;

    @Override
    public boolean isPageGenerationRepairRequired(UUID deploymentId) {
        return jpaDeploymentRepository.isPageGenerationRepairRequired(deploymentId);
    }

    @Override
    public Optional<UUID> getPageGenerationRequestId(UUID deploymentId) {
        return jpaDeploymentRepository.getPageGenerationRequestId(deploymentId);
    }

    @Override
    public void requestPageGenerationIfAbsent(UUID deploymentId) {
        jpaDeploymentRepository.requestPageGenerationIfAbsent(deploymentId, UUID.randomUUID());
    }

    @Override
    public void completePageGenerationRequest(UUID deploymentId, UUID requestId) {
        jpaDeploymentRepository.completePageGenerationRequest(deploymentId, requestId);
    }

    @Override
    public void resumePageGeneration(UUID deploymentId) {
        jpaDeploymentRepository.resumePageGeneration(deploymentId, UUID.randomUUID());
    }

    @Override
    public void suppressPageGeneration(UUID deploymentId, ZonedDateTime pageStateTimestamp) {
        jpaDeploymentRepository.suppressPageGeneration(deploymentId, pageStateTimestamp);
    }

    @Override
    public int releaseLegacyPageGeneration(int limit, ZonedDateTime from, ZonedDateTime to) {
        List<UUID> deploymentIds = jpaDeploymentRepository.findLegacyPageGenerationIds(
                from, to, PageRequest.of(0, limit));
        if (!deploymentIds.isEmpty()) {
            jpaDeploymentRepository.releaseLegacyPageGeneration(deploymentIds);
        }
        return deploymentIds.size();
    }

    @Override
    public Deployment save(Deployment deployment) {
        return jpaDeploymentRepository.save(deployment);
    }

    @Override
    public Deployment getById(UUID id) {
        return jpaDeploymentRepository.findById(id).orElseThrow();
    }

    @Override
    public Optional<Deployment> findById(UUID id) {
        return jpaDeploymentRepository.findById(id);
    }

    @Override
    public List<Deployment> findAllById(Collection<UUID> deploymentIds) {
        List<Deployment> deployments = new ArrayList<>();
        jpaDeploymentRepository.findAllById(deploymentIds).forEach(deployments::add);
        return deployments;
    }

    @Override
    public Optional<Deployment> findByExternalId(String externalId) {
        return jpaDeploymentRepository.findByExternalId(externalId);
    }

    @Override
    public List<Deployment> findStartedBetween(ZonedDateTime from, ZonedDateTime to) {
        return entityManager.createQuery("""
                        select d from Deployment d
                        join fetch d.componentVersion cv
                        join fetch cv.component c
                        join fetch c.system
                        join fetch d.environment
                        left join fetch d.changelog
                        where d.startedAt >= :from and d.startedAt < :to
                        order by d.startedAt, d.externalId
                        """, Deployment.class)
                .setParameter("from", from)
                .setParameter("to", to)
                .getResultList();
    }

    @Override
    public List<UUID> findIdsByDeploymentUnitCoordinates(String coordinates) {
        return entityManager.createQuery("""
                        select d.id from Deployment d where d.componentVersion.deploymentUnit.coordinates = :coordinates
                        """, UUID.class)
                .setParameter("coordinates", coordinates)
                .getResultList();
    }

    @Override
    public List<UUID> findIdsByReferenceIdentifier(String referenceIdentifier) {
        return entityManager.createQuery("""
                        select d.id from Deployment d join d.referenceIdentifiers r where r = :referenceIdentifier
                        """, UUID.class)
                .setParameter("referenceIdentifier", referenceIdentifier)
                .getResultList();
    }

    @Override
    public List<UUID> findIdsBySystemId(UUID systemId) {
        return entityManager.createQuery("""
                        select d.id from Deployment d where d.componentVersion.component.system.id = :systemId
                        """, UUID.class)
                .setParameter("systemId", systemId)
                .getResultList();
    }

    @Override
    public Optional<Deployment> findByExternalIdForUpdate(String externalId) {
        return jpaDeploymentRepository.findByExternalIdForUpdate(externalId);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<Deployment> search(DeploymentSearchCriteria criteria, Pageable pageable) {
        Page<Deployment> page = jpaDeploymentRepository.findAll(searchSpecification(criteria), pageable);
        initializeSearchCollections(page.getContent());
        return page;
    }

    private void initializeSearchCollections(List<Deployment> deployments) {
        if (deployments.isEmpty()) {
            return;
        }
        List<UUID> ids = deployments.stream().map(Deployment::getId).toList();
        // Fetch one collection per query to avoid a Cartesian product and preserve database pagination.
        for (String collection : List.of("links", "properties", "referenceIdentifiers", "deploymentTypes", "finalDeploymentEnvironments")) {
            entityManager.createQuery("select d from Deployment d left join fetch d." + collection
                            + " where d.id in :ids", Deployment.class)
                    .setParameter("ids", ids).getResultList();
        }
        entityManager.createQuery("""
                        select d from Deployment d
                        left join fetch d.changelog c
                        left join fetch c.jiraIssueKeys
                        where d.id in :ids
                        """, Deployment.class)
                .setParameter("ids", ids).getResultList();
    }

    private static Specification<Deployment> searchSpecification(DeploymentSearchCriteria criteria) {
        return (root, query, cb) -> {
            // Only to-one fetches belong in the paginated query; the count query needs no fetches.
            if (Deployment.class.equals(query.getResultType())) {
                root.fetch(ENVIRONMENT, JoinType.LEFT);
                root.fetch("componentVersion", JoinType.LEFT)
                        .fetch(COMPONENT, JoinType.LEFT).fetch(SYSTEM, JoinType.LEFT);
                root.fetch("changelog", JoinType.LEFT);
            }
            List<Predicate> predicates = new ArrayList<>();
            addTimePredicates(criteria, root, cb, predicates);
            addDeploymentPredicates(criteria, root, cb, predicates);
            addJiraPredicates(criteria, root, query, cb, predicates);
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static void addTimePredicates(DeploymentSearchCriteria criteria, Root<Deployment> root,
                                          CriteriaBuilder cb, List<Predicate> predicates) {
        if (criteria.from() != null) {
            predicates.add(cb.greaterThanOrEqualTo(root.get("startedAt"), criteria.from()));
        }
        if (criteria.to() != null) {
            predicates.add(cb.lessThan(root.get("startedAt"), criteria.to()));
        }
    }

    private static void addDeploymentPredicates(DeploymentSearchCriteria criteria, Root<Deployment> root,
                                                CriteriaBuilder cb, List<Predicate> predicates) {
        if (criteria.environment() != null) {
            predicates.add(cb.equal(root.join(ENVIRONMENT, JoinType.INNER).get(NAME), criteria.environment()));
        }
        Join<Deployment, ?> componentVersion = root.join("componentVersion", JoinType.INNER);
        Join<?, ?> component = componentVersion.join(COMPONENT, JoinType.INNER);
        if (criteria.system() != null) {
            predicates.add(cb.equal(component.join(SYSTEM, JoinType.INNER).get(NAME), criteria.system()));
        }
        if (criteria.component() != null) {
            predicates.add(cb.equal(component.get(NAME), criteria.component()));
        }
        if (criteria.version() != null) {
            predicates.add(cb.equal(componentVersion.get("versionName"), criteria.version()));
        }
        if (criteria.state() != null) {
            predicates.add(cb.equal(root.get("state"), criteria.state()));
        }
    }

    private static void addJiraPredicates(DeploymentSearchCriteria criteria, Root<Deployment> root,
                                          CriteriaQuery<?> query, CriteriaBuilder cb, List<Predicate> predicates) {
        if (criteria.jiraProject() != null) {
            predicates.add(hasJiraKey(root, query, cb, criteria.jiraProject() + "-", false));
        }
        if (criteria.jiraIssue() != null) {
            predicates.add(hasJiraKey(root, query, cb, criteria.jiraIssue(), true));
        }
    }

    private static Predicate hasJiraKey(
            Root<Deployment> deployment,
            CriteriaQuery<?> query,
            CriteriaBuilder cb,
            String value,
            boolean exact) {
        Subquery<Integer> subquery = query.subquery(Integer.class);
        Root<Deployment> correlatedDeployment = subquery.correlate(deployment);
        Join<Deployment, Changelog> changelog = correlatedDeployment.join("changelog", JoinType.INNER);
        SetJoin<Changelog, String> issueKey = changelog.joinSet("jiraIssueKeys", JoinType.INNER);
        subquery.select(cb.literal(1));
        // Stored keys are normalized (on write, and by migration V38 for older ones), like the value. Comparing the
        // column itself lets the database use the index on issue_key and its column statistics; a function on the
        // column would prevent both and make the planner misjudge rare keys. The prefix match cannot use the index,
        // but compares the stored key the same way.
        Predicate issuePredicate = exact
                ? cb.equal(issueKey, value)
                : cb.equal(cb.locate(issueKey, value), 1);
        subquery.where(issuePredicate);
        return cb.exists(subquery);
    }

    @Override
    public List<Deployment> findAllDeploymentForSystemAndEnv(System system, Environment environment) {
        return jpaDeploymentRepository.findAllDeploymentForSystemAndEnv(environment.getId(), system.getId());
    }

    @Override
    public List<Deployment> findAllDeploymentsForSystemStartedBetween(System system, ZonedDateTime from, ZonedDateTime to) {
        return jpaDeploymentRepository.findAllDeploymentsForSystemStartedBetween(system.getId(), from, to);
    }

    @Override
    public List<Integer> findAllDeploymentsYearsForSystemAndEnv(System system, Environment environment) {
        return jpaDeploymentRepository.findAllDeploymentForSystemAndEnv(environment.getId(), system.getId())
                .stream()
                .map(deployment -> deployment.getStartedAt().getYear())
                .distinct()
                .toList();
    }

    @Override
    public List<Deployment> findDeploymentForSystemAndEnvLimited(System system, Environment environment, int limit) {
        Pageable pageable = PageRequest.of(0, limit);
        Page<Deployment> deploymentPage = jpaDeploymentRepository.findDeploymentForSystemAndEnvLimited(
                environment.getId(),
                system.getId(),
                pageable);
        return deploymentPage.stream().toList();
    }

    @Override
    public List<Deployment> findDeploymentForEnvLimited(Environment environment, ZonedDateTime minStartedAt, int limit) {
        Pageable pageable = PageRequest.of(0, limit);
        Page<Deployment> deploymentPage = jpaDeploymentRepository.findDeploymentForEnvLimited(
                environment.getId(),
                minStartedAt,
                pageable);
        return deploymentPage.stream().toList();
    }

    @Override
    public List<UUID> getDeploymentIdsWithMissingOrOutdatedGeneratedPages(int limit, ZonedDateTime from, ZonedDateTime to) {
        Pageable pageable = PageRequest.of(0, limit);
        return jpaDeploymentRepository.getDeploymentIdsMissingOrOutdatedGeneratedPages(from, to, pageable);
    }

    @Override
    public List<UUID> getDeploymentIdsWithMissingOrOutdatedGeneratedPages(int limit, ZonedDateTime to) {
        Pageable pageable = PageRequest.of(0, limit);
        return jpaDeploymentRepository.getAllDeploymentIdsMissingOrOutdatedGeneratedPages(to, pageable);
    }

    @Override
    public void markPageGenerationAttempted(List<UUID> deploymentIds, ZonedDateTime attemptedAt) {
        jpaDeploymentRepository.markPageGenerationAttempted(deploymentIds, attemptedAt);
    }

    @Override
    public long countDeploymentsWithMissingOrOutdatedGeneratedPages(ZonedDateTime from) {
        return jpaDeploymentRepository.countDeploymentsWithMissingOrOutdatedGeneratedPages(from);
    }

    @Override
    @Transactional(readOnly = true)
    public List<DeploymentMetricIdentity> findDeploymentMetricIdentities() {
        return jpaDeploymentRepository.findMetricIdentities();
    }

    @Override
    @Transactional(readOnly = true)
    public List<DeploymentMetricIdentity> findStartedDeploymentMetricIdentities() {
        return jpaDeploymentRepository.findMetricIdentitiesByState(DeploymentState.STARTED);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordTerminalDeploymentMetric(DeploymentTerminalMetricEvent event) {
        List<String> requestedTypes = event.deploymentTypes().stream()
                .sorted()
                .map(Enum::name)
                .toList();
        if (requestedTypes.isEmpty()) {
            return;
        }

        String values = IntStream.range(0, requestedTypes.size())
                .mapToObj(index -> "(:deploymentId, :deploymentType" + index + ", :system, :component, " +
                        ":environment, :state, :endedAt, :stagingVersion, :componentId)")
                .collect(Collectors.joining(", "));
        var query = entityManager.createNativeQuery("""
                        insert into deployment_metric_event
                            (deployment_id, deployment_type, system_name, component_name,
                             environment_name, deployment_state, ended_at, staging_version, component_id)
                        values %s
                        on conflict do nothing
                        """.formatted(values))
                .setParameter("deploymentId", event.deploymentId())
                .setParameter(SYSTEM, event.system())
                .setParameter(COMPONENT, event.component())
                .setParameter(ENVIRONMENT, event.environment())
                .setParameter("state", event.state().name())
                .setParameter("endedAt", event.endedAt())
                .setParameter("stagingVersion", event.stagingVersion())
                .setParameter("componentId", event.componentId());
        IntStream.range(0, requestedTypes.size()).forEach(index ->
                query.setParameter("deploymentType" + index, requestedTypes.get(index)));
        query.executeUpdate();
    }

    @Override
    @Transactional
    public void reconcileTerminalDeploymentMetrics() {
        // Enrich existing metric events from pre-upgrade instances while deployments are still retained.
        entityManager.createNativeQuery("""
                update deployment_metric_event metric
                set staging_version = (
                    select cv.version_name from deployment d
                    join component_version cv on cv.id = d.component_version_id
                    where d.id = metric.deployment_id),
                    component_id = (
                        select cv.component_id from deployment d
                        join component_version cv on cv.id = d.component_version_id
                        where d.id = metric.deployment_id)
                where (metric.staging_version is null or metric.component_id is null) and metric.deployment_type = 'CODE'
                  and metric.deployment_state = 'SUCCESS'
                  and exists (select 1 from deployment d where d.id = metric.deployment_id
                              and d.state = 'SUCCESS' and d.sequence <> 'UNDEPLOYED')
                """).executeUpdate();
        entityManager.createNativeQuery("""
                        insert into deployment_metric_event
                            (deployment_id, deployment_type, system_name, component_name,
                             environment_name, deployment_state, ended_at, staging_version, component_id)
                        select deployment.id,
                               deployment_type.type,
                               system.name,
                               component.name,
                               environment.name,
                               deployment.state,
                               deployment.ended_at,
                               case when deployment.state = 'SUCCESS' and deployment.sequence <> 'UNDEPLOYED'
                                    and deployment_type.type = 'CODE' then component_version.version_name end,
                               component.id
                        from deployment
                        join deployment_types deployment_type on deployment_type.deployment_id = deployment.id
                        join component_version on component_version.id = deployment.component_version_id
                        join component on component.id = component_version.component_id
                        join system on system.id = component.system_id
                        join environment on environment.id = deployment.environment_id
                        where deployment.state in ('SUCCESS', 'FAILURE', 'CANCELLED')
                          and not exists (
                              select 1
                              from deployment_metric_event metric_event
                              where metric_event.deployment_id = deployment.id
                                and metric_event.deployment_type = deployment_type.type
                          )
                        on conflict do nothing
                        """)
                .executeUpdate();
    }

    @Override
    @Transactional(readOnly = true)
    public List<DeploymentMetricValue> findDeploymentMetricValues() {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("""
                        select system_name, component_name, environment_name, deployment_type, deployment_state, count(*)
                        from deployment_metric_event
                        where deployment_state in ('SUCCESS', 'FAILURE', 'CANCELLED')
                        group by system_name, component_name, environment_name, deployment_type, deployment_state
                        """)
                .getResultList();
        return rows.stream()
                .map(row -> new DeploymentMetricValue(
                        (String) row[0],
                        (String) row[1],
                        (String) row[2],
                        DeploymentType.valueOf((String) row[3]),
                        DeploymentState.valueOf((String) row[4]),
                        ((Number) row[5]).longValue()))
                .toList();
    }

    @Override
    public Optional<Deployment> getLastDeploymentForComponent(ch.admin.bit.jeap.deploymentlog.domain.Component component,
                                                              Environment env) {
        List<Deployment> results = jpaDeploymentRepository.getLastDeploymentsForComponent(component, env, PageRequest.of(0, 1));
        return results.stream().findFirst();
    }

    @Override
    public Optional<Deployment> getLastSuccessfulDeploymentForComponent(ch.admin.bit.jeap.deploymentlog.domain.Component component,
                                                                        Environment env) {
        List<Deployment> results = jpaDeploymentRepository.getLastSuccessfulDeploymentsForComponent(component, env, PageRequest.of(0, 1));
        return results.stream().findFirst();
    }

    @Override
    public Optional<Deployment> getLastSuccessfulCodeDeploymentForComponentDifferentToVersion(Component component, Environment env, String version) {
        List<Deployment> results = jpaDeploymentRepository.getSuccessfulCodeDeploymentsForComponentDifferentToVersion(
                component, env, version, PageRequest.of(0, 1));
        return results.stream().findFirst();
    }

    @Override
    public String getSystemNameForDeployment(UUID deploymentId) {
        return jpaDeploymentRepository.getSystemNameForDeployment(deploymentId);
    }

    @Override
    public String getComponentNameForDeployment(UUID deploymentId) {
        return jpaDeploymentRepository.getComponentNameForDeployment(deploymentId);
    }

    @Override
    public Optional<Deployment> getLastDeploymentForBusinessVersion(Component component,
                                                                    Environment environment,
                                                                    String versionName,
                                                                    UUID excludedDeploymentId) {
        return jpaDeploymentRepository.findLastDeploymentForBusinessVersion(component, environment, versionName,
                        excludedDeploymentId, PageRequest.of(0, 1))
                .stream()
                .findFirst();
    }

    @Override
    public boolean hasSuccessfulDeploymentForBusinessVersion(Component component,
                                                              Environment environment,
                                                              String versionName,
                                                              UUID excludedDeploymentId) {
        return jpaDeploymentRepository.existsSuccessfulDeploymentForBusinessVersion(component, environment,
                versionName, excludedDeploymentId);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsCodeDeploymentForComponent(UUID componentId) {
        return jpaDeploymentRepository.existsCodeDeploymentForComponent(componentId);
    }

    @Override
    public List<Deployment> findDeploymentsWithJiraIssuesStartedAtOrAfter(ZonedDateTime startedAt) {
        return jpaDeploymentRepository.findDeploymentsWithJiraIssuesStartedAtOrAfter(startedAt);
    }

    @Override
    public List<Deployment> findDeploymentsWithJiraIssuesOfProjectStartedAtOrAfter(String projectKey,
                                                                                ZonedDateTime startedAt) {
        return jpaDeploymentRepository.findDeploymentsWithJiraIssuesMatchingStartedAtOrAfter(
                projectKey.trim().toUpperCase(Locale.ROOT) + "-%", startedAt);
    }

    @Override
    public List<String> findDistinctJiraIssueKeys() {
        return jpaDeploymentRepository.findDistinctJiraIssueKeys();
    }

    @Override
    public List<Deployment> findAllDeploymentsWithJiraIssuesOfProject(String projectKey) {
        // The key is matched literally: '_' (allowed in project keys) and '%' are no wildcards here
        String literalKey = projectKey.trim().toUpperCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return jpaDeploymentRepository.findAllDeploymentsWithJiraIssuesMatching(literalKey + "-%");
    }

    @Override
    public List<Deployment> findCodeDeploymentsForJiraIssues(Set<String> normalizedIssueKeys) {
        if (normalizedIssueKeys.isEmpty()) {
            return List.of();
        }
        return jpaDeploymentRepository.findCodeDeploymentsForJiraIssues(normalizedIssueKeys);
    }

    @Override
    public List<Deployment> findDeploymentsForJiraIssues(Set<String> normalizedIssueKeys) {
        if (normalizedIssueKeys.isEmpty()) {
            return List.of();
        }
        return jpaDeploymentRepository.findDeploymentsForJiraIssues(normalizedIssueKeys);
    }
}
