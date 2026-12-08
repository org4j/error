package io.github.org4j.error.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.org4j.error.enums.ErrorExceptionStatus;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class GeneralExceptionTest {

  @Test
  void carriesItsStatusParametersAndCause() {
    IllegalStateException cause = new IllegalStateException("down");
    GeneralException ex = new GeneralException(ErrorExceptionStatus.INTERNAL_ERROR, cause, "a", 1);
    assertThat(ex.getStatus()).isEqualTo(ErrorExceptionStatus.INTERNAL_ERROR);
    assertThat(ex.getMessage()).isEqualTo("INTERNAL_ERROR");
    assertThat(ex.getParams()).containsExactly("a", 1);
    assertThat(ex.getCause()).isSameAs(cause);
    assertThat(ex.getSubErrors()).isEmpty();
    assertThat(ex.getRetryAfter()).isNull();
  }

  @Test
  void collectsSubErrorsAndAWait() {
    GeneralException ex =
        new GeneralException(ErrorExceptionStatus.FORBIDDEN)
            .subError("-240", "Insufficient funds")
            .subError(null, null)
            .retryAfter(Duration.ofSeconds(3));
    assertThat(ex.getSubErrors())
        .containsExactly(
            new GeneralException.SubError("-240", "Insufficient funds"),
            new GeneralException.SubError(null, null));
    assertThat(ex.getRetryAfter()).isEqualTo(Duration.ofSeconds(3));
  }

  @Test
  void nothingItHoldsChangesFromOutside() {
    Object[] params = new Object[] {"a"};
    GeneralException ex = new GeneralException(ErrorExceptionStatus.FORBIDDEN, params);
    params[0] = "b";
    ex.getParams()[0] = "c";
    assertThat(ex.getParams()).containsExactly("a");
    assertThatThrownBy(() -> ex.getSubErrors().clear())
        .isInstanceOf(UnsupportedOperationException.class);
  }
}
