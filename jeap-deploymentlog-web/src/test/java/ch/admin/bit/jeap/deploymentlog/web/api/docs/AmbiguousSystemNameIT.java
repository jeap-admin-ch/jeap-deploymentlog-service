package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.SystemRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.util.Locale;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Outside the docs API too, a system name that matches several systems ignoring case and none exactly is a conflict
 * the caller resolves by naming one of them exactly, and each of them is found by its exact name.
 */
class AmbiguousSystemNameIT extends DocsApiTestBase {

    @Autowired
    private SystemRepository systemRepository;

    @Test
    void theRestApi_answersAnAmbiguousSystemNameWithConflict_andFindsEachSystemByItsExactName() throws Exception {
        String lower = uniqueName("inventory");
        String capitalized = "I" + lower.substring(1);
        systemRepository.save(new System(lower));
        systemRepository.save(new System(capitalized));

        mockMvc.perform(get("/api/system/{systemName}", lower.toUpperCase(Locale.ROOT))
                        .header(HttpHeaders.AUTHORIZATION, BASIC_WRITE))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("AMBIGUOUS_SYSTEM_NAME"));
        for (String name : new String[]{lower, capitalized}) {
            mockMvc.perform(get("/api/system/{systemName}", name).header(HttpHeaders.AUTHORIZATION, BASIC_WRITE))
                    .andExpect(status().isOk());
        }
    }

    /**
     * A name taken by several systems ignoring case is taken: as an alias or a new name it is refused as before, not
     * answered as an ambiguous lookup, since there is no system the caller could name instead.
     */
    @Test
    void anAliasOrNewName_takenBySeveralSystemsIgnoringCase_isRefusedAsTaken() throws Exception {
        String lower = uniqueName("billing");
        String capitalized = "B" + lower.substring(1);
        String other = uniqueName("payments");
        systemRepository.save(new System(lower));
        systemRepository.save(new System(capitalized));
        systemRepository.save(new System(other));
        String upper = lower.toUpperCase(Locale.ROOT);

        mockMvc.perform(post("/api/system/{systemName}/alias/{aliasName}", other, upper)
                        .header(HttpHeaders.AUTHORIZATION, BASIC_WRITE))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/system/{oldSystemName}/migrate-to/{newSystemName}", other, upper)
                        .header(HttpHeaders.AUTHORIZATION, BASIC_WRITE))
                .andExpect(status().isBadRequest());
    }
}
