package io.github.org4j.error.handler;

import io.github.org4j.error.enums.ErrorExceptionStatus;
import io.github.org4j.error.exception.GeneralException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Spring Security's refusals thrown inside a controller, such as method security's or a missing
 * caller's, as 403 and 401 rather than 500. Apart from {@link ProblemDetailsAdvice} so that one
 * loads without Spring Security on the classpath.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SecurityRefusalAdvice {

  private final ProblemDetailsAdvice problems;

  public SecurityRefusalAdvice(ProblemDetailsAdvice problems) {
    this.problems = problems;
  }

  @ExceptionHandler(AccessDeniedException.class)
  ResponseEntity<ProblemDetail> accessDenied(AccessDeniedException ex) {
    return problems.general(new GeneralException(ErrorExceptionStatus.FORBIDDEN));
  }

  @ExceptionHandler(AuthenticationException.class)
  ResponseEntity<ProblemDetail> unauthenticated(AuthenticationException ex) {
    return problems.general(new GeneralException(ErrorExceptionStatus.UNAUTHORIZED));
  }
}
