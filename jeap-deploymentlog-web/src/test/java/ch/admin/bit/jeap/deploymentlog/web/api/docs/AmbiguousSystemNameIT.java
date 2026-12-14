package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.System;
import ch.admin.bit.jeap.deploymentlog.domain.SystemRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.util.Locale;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
}
