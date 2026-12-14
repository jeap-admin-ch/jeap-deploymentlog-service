package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.Deployment;
import ch.admin.bit.jeap.deploymentlog.domain.DeploymentRepository;
import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.SystemRepository;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.JiraProjectIssuesDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.ResourceRefDto;
import ch.admin.bit.jeap.deploymentlog.web.api.docs.model.SystemIndexDto.SystemIndexEntryDto;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The persistence context is cleared after each system and each Jira project, not once at the end: a clear only after
 * the loop would leave every system's entities in memory until then, as before.
 */
class DocsApiIndexComputationTest {

    private final SystemRepository systemRepository = mock(SystemRepository.class);
    private final DeploymentRepository deploymentRepository = mock(DeploymentRepository.class);
    private final DocsApiDtoFactory dtoFactory = mock(DocsApiDtoFactory.class);
    private final DocsApiEtagSupport etagSupport = mock(DocsApiEtagSupport.class);
    private final EntityManager entityManager = mock(EntityManager.class);
    private final DocsApiIndexComputation computation = new DocsApiIndexComputation(systemRepository,
            deploymentRepository, dtoFactory, etagSupport, entityManager);

    @Test
    void systemIndex_clearsThePersistenceContextAfterEachSystem_andSortsTheEntriesByName() {
        UUID shippingId = UUID.randomUUID();
        UUID ordersId = UUID.randomUUID();
        System shipping = new System("shipping");
        System orders = new System("orders");
        when(systemRepository.getAllSystemIds()).thenReturn(List.of(shippingId, ordersId));
        when(systemRepository.findByIdWithAliases(shippingId)).thenReturn(Optional.of(shipping));
        when(systemRepository.findByIdWithAliases(ordersId)).thenReturn(Optional.of(orders));
        when(dtoFactory.systemIndexEntry(shipping)).thenReturn(entry("shipping"));
        when(dtoFactory.systemIndexEntry(orders)).thenReturn(entry("orders"));

        var index = computation.buildSystemIndex();

        assertThat(index.systems()).extracting(SystemIndexEntryDto::name).containsExactly("orders", "shipping");
        InOrder inOrder = inOrder(systemRepository, dtoFactory, entityManager);
        inOrder.verify(systemRepository).findByIdWithAliases(shippingId);
        inOrder.verify(dtoFactory).systemIndexEntry(shipping);
        inOrder.verify(entityManager).clear();
        inOrder.verify(systemRepository).findByIdWithAliases(ordersId);
        inOrder.verify(dtoFactory).systemIndexEntry(orders);
        inOrder.verify(entityManager).clear();
    }

    @Test
    void jiraProjectIndex_clearsThePersistenceContextAfterEachProject() {
        List<Deployment> ofOrd = List.of(mock(Deployment.class));
        List<Deployment> ofShp = List.of(mock(Deployment.class));
        when(deploymentRepository.findDistinctJiraIssueKeys()).thenReturn(List.of("SHP-1", "ORD-1", "ORD-2"));
        when(deploymentRepository.findAllDeploymentsWithJiraIssuesOfProject("ORD")).thenReturn(ofOrd);
        when(deploymentRepository.findAllDeploymentsWithJiraIssuesOfProject("SHP")).thenReturn(ofShp);
        when(dtoFactory.jiraProjects(eq(ofOrd), any())).thenReturn(projects("ORD"));
        when(dtoFactory.jiraProjects(eq(ofShp), any())).thenReturn(projects("SHP"));
        when(etagSupport.entityTagOf(any())).thenReturn("sha256:1");

        var index = computation.buildJiraProjectIndex();

        assertThat(index.projects()).hasSize(2);
        InOrder inOrder = inOrder(deploymentRepository, entityManager);
        inOrder.verify(deploymentRepository).findAllDeploymentsWithJiraIssuesOfProject("ORD");
        inOrder.verify(entityManager).clear();
        inOrder.verify(deploymentRepository).findAllDeploymentsWithJiraIssuesOfProject("SHP");
        inOrder.verify(entityManager).clear();
    }

    private static SystemIndexEntryDto entry(String name) {
        return new SystemIndexEntryDto(name, null, List.of(), List.of(), new ResourceRefDto("sha256:1", "/a"),
                new ResourceRefDto("sha256:2", "/b"));
    }

    private static TreeMap<String, JiraProjectIssuesDto> projects(String key) {
        TreeMap<String, JiraProjectIssuesDto> projects = new TreeMap<>();
        projects.put(key, new JiraProjectIssuesDto(key, List.of()));
        return projects;
    }
}
