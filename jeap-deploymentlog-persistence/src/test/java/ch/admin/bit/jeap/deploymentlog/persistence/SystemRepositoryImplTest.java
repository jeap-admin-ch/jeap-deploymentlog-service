package ch.admin.bit.jeap.deploymentlog.persistence;

import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.SystemAlias;
import ch.admin.bit.jeap.deploymentlog.domain.SystemAliasRepository;
import ch.admin.bit.jeap.deploymentlog.domain.SystemRepository;
import ch.admin.bit.jeap.deploymentlog.domain.exception.AmbiguousSystemNameException;
import jakarta.persistence.EntityManager;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.ContextConfiguration;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@ContextConfiguration(classes = PersistenceConfiguration.class)
@Slf4j
class SystemRepositoryImplTest {

    @Autowired
    private SystemRepository systemRepository;

    @Autowired
    private SystemAliasRepository systemAliasRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void findByNameIgnoreCase() {
        systemRepository.save(new System("TEST"));

        Optional<System> system = systemRepository.findByNameIgnoreCase("test");
        assertThat(system).isPresent();
    }

    @Test
    void findByNameIgnoreCase_whenNamesDifferOnlyInCase_findsEachByItsExactName() {
        System upper = systemRepository.save(new System("Orders"));
        System lower = systemRepository.save(new System("orders"));
        entityManager.flush();

        assertThat(systemRepository.findByNameIgnoreCase("Orders")).contains(upper);
        assertThat(systemRepository.findByNameIgnoreCase("orders")).contains(lower);
    }

    @Test
    void findByNameIgnoreCase_whenSeveralMatchIgnoringCaseAndNoneExactly_throws() {
        systemRepository.save(new System("Orders"));
        systemRepository.save(new System("orders"));
        entityManager.flush();

        assertThatThrownBy(() -> systemRepository.findByNameIgnoreCase("ORDERS"))
                .isInstanceOf(AmbiguousSystemNameException.class)
                .hasMessageContaining("Orders, orders");
    }

    @Test
    void findByNameIgnoreCase_whenNoneMatches_isEmpty() {
        systemRepository.save(new System("orders"));
        entityManager.flush();

        assertThat(systemRepository.findByNameIgnoreCase("shipping")).isEmpty();
    }

    @Test
    void findByIdWithAliases_initializesTheAliases() {
        System system = systemRepository.save(new System("with-aliases"));
        systemAliasRepository.save(new SystemAlias("an-alias", system));
        entityManager.flush();
        entityManager.clear();

        System found = systemRepository.findByIdWithAliases(system.getId()).orElseThrow();

        assertThat(Hibernate.isInitialized(found.getAliases())).isTrue();
        assertThat(found.getAliases()).extracting(SystemAlias::getName).containsExactly("an-alias");
    }

    @Test
    void findAllWithAliases_returnsEverySystemOnce_withItsAliasesInitialized() {
        System withAliases = systemRepository.save(new System("with-aliases"));
        systemAliasRepository.save(new SystemAlias("alias-1", withAliases));
        systemAliasRepository.save(new SystemAlias("alias-2", withAliases));
        systemRepository.save(new System("without-aliases"));
        entityManager.flush();
        entityManager.clear();

        List<System> systems = systemRepository.findAllWithAliases();

        assertThat(systems).extracting(System::getName)
                .as("one entry per system, not per alias")
                .doesNotHaveDuplicates()
                .contains("with-aliases", "without-aliases");
        assertThat(systems).allMatch(system -> Hibernate.isInitialized(system.getAliases()));
        assertThat(systems.stream().filter(system -> system.getName().equals("with-aliases")).findFirst().orElseThrow()
                .getAliases()).extracting(SystemAlias::getName).containsExactlyInAnyOrder("alias-1", "alias-2");
    }
}
