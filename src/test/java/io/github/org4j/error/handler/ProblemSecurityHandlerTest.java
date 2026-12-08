package io.github.org4j.error.handler;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.org4j.error.enums.ErrorExceptionStatus;
import io.github.org4j.error.exception.GeneralException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.servlet.HandlerExceptionResolver;

class ProblemSecurityHandlerTest {

  private GeneralException resolved;
  private final HandlerExceptionResolver resolver =
      (request, response, handler, ex) -> {
        resolved = (GeneralException) ex;
        return null;
      };
  private final ProblemSecurityHandler handler = new ProblemSecurityHandler(resolver);

  @Test
  void noValidTokenIsA401ProblemWithABearerChallenge() {
    MockHttpServletResponse response = new MockHttpServletResponse();
    handler.commence(
        new MockHttpServletRequest(), response, new BadCredentialsException("expired"));

    assertThat(resolved.getStatus()).isEqualTo(ErrorExceptionStatus.UNAUTHORIZED);
    assertThat(response.getHeader(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
  }

  @Test
  void theWrongRoleIsA403Problem() {
    handler.handle(
        new MockHttpServletRequest(),
        new MockHttpServletResponse(),
        new AccessDeniedException("no role"));

    assertThat(resolved.getStatus()).isEqualTo(ErrorExceptionStatus.FORBIDDEN);
  }
}
