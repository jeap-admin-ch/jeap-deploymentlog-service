package ch.admin.bit.jeap.deploymentlog.web.api;

import ch.admin.bit.jeap.deploymentlog.domain.exception.AmbiguousSystemNameException;
import ch.admin.bit.jeap.deploymentlog.jira.JiraUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

class RestResponseExceptionHandlerTest {

    @Test
    void handleRestClientResponseException() {
        RestResponseExceptionHandler restResponseExceptionHandler = new RestResponseExceptionHandler();
        RestClientResponseException ex = new RestClientResponseException("msg", 400, "text", null, "body".getBytes(UTF_8), UTF_8);
        ResponseEntity<String> responseEntity = restResponseExceptionHandler.handleRestClientResponseException(ex);

        assertEquals(HttpStatus.BAD_REQUEST, responseEntity.getStatusCode());
        assertEquals("Rest client request failed: 400 text msg body", responseEntity.getBody());
    }

    @Test
    void handleAmbiguousSystemNameException_answersConflictWithTheCandidates() {
        RestResponseExceptionHandler restResponseExceptionHandler = new RestResponseExceptionHandler();

        ResponseEntity<ProblemDetail> response = restResponseExceptionHandler.handleAmbiguousSystemNameException(
                new AmbiguousSystemNameException("ORDERS", List.of("Orders", "orders")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getDetail()).contains("ORDERS", "Orders, orders");
        assertThat(response.getBody().getProperties()).containsEntry("errorCode", "AMBIGUOUS_SYSTEM_NAME");
    }

    @Test
    void handleJiraUnavailableException() {
        RestResponseExceptionHandler restResponseExceptionHandler = new RestResponseExceptionHandler();
        JiraUnavailableException ex = JiraUnavailableException.jiraNotAvailable(new ResourceAccessException("connection refused"));
        ResponseEntity<String> responseEntity = restResponseExceptionHandler.handleJiraUnavailableException(ex);

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, responseEntity.getStatusCode());
        assertEquals("Jira is not available - the ready-for-deploy check could not be executed", responseEntity.getBody());
    }

}
