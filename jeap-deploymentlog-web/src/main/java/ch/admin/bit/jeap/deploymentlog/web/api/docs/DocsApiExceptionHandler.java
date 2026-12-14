package ch.admin.bit.jeap.deploymentlog.web.api.docs;

import ch.admin.bit.jeap.deploymentlog.domain.exception.AmbiguousSystemNameException;
import ch.admin.bit.jeap.deploymentlog.domain.exception.DeploymentNotFoundException;
import ch.admin.bit.jeap.deploymentlog.domain.exception.SystemNotFoundException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Answers the errors of the docs API as RFC 9457 problem documents. Ordered before the handler of {@code /api/**},
 * which handles some of the same exceptions in its own way.
 */
@RestControllerAdvice(basePackageClasses = DocsApiExceptionHandler.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class DocsApiExceptionHandler {

    @ExceptionHandler({SystemNotFoundException.class, DeploymentNotFoundException.class,
            DeploymentDayNotFoundException.class, JiraProjectNotFoundException.class})
    ProblemDetail handleNotFound(Exception ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    /**
     * A system name that differs from several systems' names in case only, and from none exactly: which one is meant
     * is for the caller to decide, by the exact name the systems index lists.
     */
    @ExceptionHandler(AmbiguousSystemNameException.class)
    ProblemDetail handleAmbiguousSystemName(AmbiguousSystemNameException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ProblemDetail handleInvalidParameter(MethodArgumentTypeMismatchException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "'%s' is not a valid %s".formatted(ex.getValue(), ex.getName()));
    }
}
