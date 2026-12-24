package io.github.org4j.error.constant;

import io.github.org4j.error.property.ErrorStarterProperties;
import java.util.regex.Pattern;

/** Names a problem detail carries on the wire, and where the error definitions are bound. */
public final class ErrorConstants {

  /** The prefix of the error definitions: {@code org4j.error.codes.<CODE>}. */
  public static final String PROPERTIES_PREFIX = "org4j.error";

  /** The problem's stable code, and a sub-error's. */
  public static final String CODE_PROPERTY = "code";

  /** The trace id of the request that failed. */
  public static final String REQUEST_ID_PROPERTY = "requestId";

  /** The failing fields of a {@code VALIDATION_FAILED} problem, each {@code {field, message}}. */
  public static final String ERRORS_PROPERTY = "errors";

  /** A third party's own codes, each {@code {code, message}}. */
  public static final String SUB_ERRORS_PROPERTY = "subErrors";

  /** When no message source is set. */
  public static final String WRONG_TYPE = "The value has the wrong type.";

  public static final String FIELD = "field";
  public static final String MESSAGE = "message";
  public static final String TRACE_ID_MDC = "traceId";

  public static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\d{1,9})}");

  public static final String LOG_PROBLEM = "✗ %d %s | %s | %s";
  public static final String LOG_INVALID = "invalid fields ";
  public static final String LOG_NO_DEFINITION = "No definition for error %s; answering 500";

  public static final ErrorStarterProperties.ErrorDefinition LAST_RESORT =
      new ErrorStarterProperties.ErrorDefinition(
          500, "internal-error", true, "Something went wrong.", null, null);

  public static final String BEARER_CHALLENGE = "Bearer";
  public static final String BOOT_WEB_MVC =
      "org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration";
  public static final String EXCEPTION_RESOLVER = "handlerExceptionResolver";

  private ErrorConstants() {}
}
