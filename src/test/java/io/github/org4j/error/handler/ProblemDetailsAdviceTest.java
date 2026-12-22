package io.github.org4j.error.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.org4j.error.constant.ErrorConstants;
import io.github.org4j.error.exception.GeneralException;
import io.github.org4j.error.exception.StatusThrowable;
import io.github.org4j.error.property.ErrorStarterProperties;
import io.github.org4j.masking.Masking;
import io.github.org4j.masking.MaskingRules;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@ExtendWith(OutputCaptureExtension.class)
class ProblemDetailsAdviceTest {

  record Paging(Integer page) {}

  record Signup(@Size(min = 2) String name, @Email String email) {}

  enum TestStatus implements StatusThrowable {
    EMAIL_TAKEN,
    CARD_DECLINED,
    NOT_DEFINED;

    @Override
    public String getType() {
      return name();
    }
  }

  @RestController
  static class Endpoints {
    @PostMapping("/signup")
    void signup(@Valid @RequestBody Signup body) {}

    @GetMapping("/taken")
    void taken() {
      throw new GeneralException(TestStatus.EMAIL_TAKEN, "aziz@example.uz");
    }

    @GetMapping("/refused")
    void refused() {
      throw new GeneralException(TestStatus.EMAIL_TAKEN, "aziz@example.uz")
          .subError("-240", "Insufficient funds!");
    }

    @GetMapping("/undefined")
    void undefined() {
      throw new GeneralException(TestStatus.NOT_DEFINED);
    }

    @GetMapping("/later")
    void later() {
      throw new GeneralException(TestStatus.EMAIL_TAKEN, "aziz@example.uz")
          .retryAfter(Duration.ofMillis(41_200));
    }

    @PostMapping("/service")
    void service() {
      Set<ConstraintViolation<Signup>> violations =
          Validation.buildDefaultValidatorFactory()
              .getValidator()
              .validate(new Signup("a", "nope"));
      throw new ConstraintViolationException(violations);
    }

    @GetMapping("/denied")
    void denied() {
      throw new AuthorizationDeniedException("denied", new AuthorizationDecision(false));
    }

    @GetMapping("/no-caller")
    void noCaller() {
      throw new AuthenticationCredentialsNotFoundException("no caller");
    }

    @GetMapping("/bins/{digits}")
    void bins(@PathVariable int digits, @RequestParam(required = false) Integer page) {}

    @GetMapping("/list")
    void list(@Valid Paging paging) {}

    @GetMapping("/odd{rest}")
    void odd() {
      throw new IllegalStateException("odd");
    }

    @GetMapping("/card")
    void card() {
      throw new GeneralException(TestStatus.CARD_DECLINED, "pan=8600301234567890")
          .subError("SCHEME_ERR", "declined with client_secret=s3cr3t");
    }

    @GetMapping("/boom")
    void boom() {
      throw new IllegalStateException("db password is hunter2");
    }
  }

  private final MockMvc mvc = mvc();

  /** A service's own errors. */
  @Nested
  class OwnErrors {

    @Test
    void ownErrorsTakeStatusTitleAndMessageFromTheirDefinition() throws Exception {
      mvc.perform(get("/taken"))
          .andExpect(status().isConflict())
          .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
          .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"))
          .andExpect(jsonPath("$.title").value("email-taken"))
          .andExpect(jsonPath("$.detail").value("aziz@example.uz is already registered."));
      mvc.perform(get("/taken").header("Accept-Language", "uz"))
          .andExpect(jsonPath("$.detail").value("aziz@example.uz allaqachon roʻyxatdan oʻtgan."));
    }

    @Test
    void aThirdPartysOwnCodesTravelAsSubErrors() throws Exception {
      mvc.perform(get("/refused"))
          .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"))
          .andExpect(jsonPath("$.subErrors[0].code").value("-240"))
          .andExpect(jsonPath("$.subErrors[0].message").value("Insufficient funds!"));
      mvc.perform(get("/taken")).andExpect(jsonPath("$.subErrors").doesNotExist());
    }

    @Test
    void anErrorWithoutADefinitionIsAPlain500() throws Exception {
      mvc.perform(get("/undefined"))
          .andExpect(status().isInternalServerError())
          .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }

    @Test
    void aLimitThatLiftsSaysWhenInWholeSeconds() throws Exception {
      mvc.perform(get("/later")).andExpect(header().string("Retry-After", "42"));
      mvc.perform(get("/taken")).andExpect(header().doesNotExist("Retry-After"));
    }
  }

  /** Invalid input, from a controller or a validated service. */
  @Nested
  class InvalidInput {

    @Test
    void invalidInputListsTheFailingFields() throws Exception {
      mvc.perform(
              post("/signup")
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"name\":\"a\",\"email\":\"nope\"}"))
          .andExpect(status().isBadRequest())
          .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
          .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
          .andExpect(
              jsonPath("$.errors[*].field").value(Matchers.containsInAnyOrder("name", "email")));
    }

    @Test
    void aValueOfTheWrongTypeNamesNoJavaClass() throws Exception {
      mvc.perform(get("/list").param("page", "abc"))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
          .andExpect(jsonPath("$.errors[0].field").value("page"))
          .andExpect(
              jsonPath("$.errors[0].message").value("'abc' isn't a valid value for 'page'."));
      mvc.perform(get("/list").param("page", "abc").header("Accept-Language", "ru"))
          .andExpect(
              jsonPath("$.errors[0].message").value("«abc» — недопустимое значение для «page»."));
    }

    @Test
    void aValidatedServicesRefusalIsA400ListingItsFields() throws Exception {
      mvc.perform(post("/service"))
          .andExpect(status().isBadRequest())
          .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
          .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
          .andExpect(
              jsonPath("$.errors[*].field").value(Matchers.containsInAnyOrder("name", "email")));
    }
  }

  /** Spring's own errors, security's, and the unexpected. */
  @Nested
  class Framework {

    @Test
    void frameworkErrorsGetACodeNamedAfterTheStatus() throws Exception {
      mvc.perform(delete("/taken"))
          .andExpect(status().isMethodNotAllowed())
          .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
      mvc.perform(post("/signup").contentType(MediaType.APPLICATION_JSON).content("{not json"))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void methodSecurityDenialIsA403() throws Exception {
      mvc.perform(get("/denied"))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void aMissingCallerInsideAControllerIsA401() throws Exception {
      mvc.perform(get("/no-caller"))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void unexpectedErrorsNeverLeakDetails() throws Exception {
      mvc.perform(get("/boom"))
          .andExpect(status().isInternalServerError())
          .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
          .andExpect(content().string(Matchers.not(Matchers.containsString("hunter2"))));
    }
  }

  /** What every problem carries. */
  @Nested
  class Answer {

    @Test
    void detailsSpeakTheCallersLanguage() throws Exception {
      mvc.perform(get("/boom").header("Accept-Language", "ru"))
          .andExpect(
              jsonPath("$.detail")
                  .value("На нашей стороне что-то пошло не так. Попробуйте ещё раз."));
      mvc.perform(delete("/taken").header("Accept-Language", "uz-UZ"))
          .andExpect(jsonPath("$.detail").value("Bu yerda «DELETE» usuli qoʻllab-quvvatlanmaydi."));
      mvc.perform(get("/boom").header("Accept-Language", "de"))
          .andExpect(
              jsonPath("$.detail").value("Something went wrong on our side. Please try again."));
    }

    @Test
    void everyProblemNamesItsRequestAndItsTrace() throws Exception {
      mvc.perform(get("/taken")).andExpect(jsonPath("$.instance").value("/taken"));
      mvc.perform(delete("/taken")).andExpect(jsonPath("$.instance").value("/taken"));
      MDC.put("traceId", "4bf92f3577b34da6a3ce929d0e0e4736");
      try {
        mvc.perform(get("/boom"))
            .andExpect(jsonPath("$.requestId").value("4bf92f3577b34da6a3ce929d0e0e4736"));
      } finally {
        MDC.remove("traceId");
      }
      mvc.perform(get("/boom")).andExpect(jsonPath("$.requestId").doesNotExist());
    }

    @Test
    void aPathNoUriCanHoldIsStillAProblem() throws Exception {
      mvc.perform(
              get("/odd")
                  .with(
                      request -> {
                        request.setRequestURI("/odd|path");
                        return request;
                      }))
          .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
          .andExpect(jsonPath("$.code").exists())
          .andExpect(jsonPath("$.instance").value("/odd%7Cpath"));
    }

    @Test
    void problemDetailsMasksSensitiveDataInDetailAndSubErrors() throws Exception {
      Masking masking = new Masking(MaskingRules.of(List.of("pan", "client_secret")));
      mvc(masking)
          .perform(get("/card"))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("CARD_DECLINED"))
          .andExpect(jsonPath("$.detail").value("Card pan=860030......7890 was declined."))
          .andExpect(jsonPath("$.subErrors[0].message").value("declined with client_secret=......"))
          .andExpect(
              jsonPath("$.detail").value(Matchers.not(Matchers.containsString("8600301234567890"))))
          .andExpect(
              jsonPath("$.subErrors[0].message")
                  .value(Matchers.not(Matchers.containsString("s3cr3t"))));
    }
  }

  /** The one log line per problem. */
  @Nested
  class Logging {

    @Test
    void theLogLineHoldsTheCodeButNoneOfTheCallersData(CapturedOutput output) throws Exception {
      mvc.perform(get("/taken").header("Accept-Language", "uz"));
      mvc.perform(post("/service"));
      assertThat(output)
          .contains("409 EMAIL_TAKEN | GET /taken | {0} is already registered.")
          .contains("400 VALIDATION_FAILED | POST /service")
          .doesNotContain("aziz@example.uz", "allaqachon", "nope");
    }

    @Test
    void aSpringErrorLogsItsClassNotTheCallersInput(CapturedOutput output) throws Exception {
      mvc.perform(get("/bins/12").param("page", "aziz@example.uz"))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
      assertThat(output)
          .contains("400 BAD_REQUEST | GET /bins/12 | MethodArgumentTypeMismatchException")
          .doesNotContain("aziz@example.uz");
    }

    @Test
    void theWholeLineIsMasked(CapturedOutput output) throws Exception {
      mvc(new Masking(MaskingRules.of(List.of("bins"))))
          .perform(get("/bins/8600301234567890"))
          .andExpect(status().isBadRequest());
      assertThat(output).contains("GET /bins/860030......7890").doesNotContain("8600301234567890");
    }

    @Test
    void clientErrorsLogAtWarnOrInfoAndNeverAtError(CapturedOutput output) throws Exception {
      mvc.perform(get("/taken")).andExpect(status().isConflict());
      mvc.perform(get("/card")).andExpect(status().isBadRequest());
      mvc.perform(delete("/taken")).andExpect(status().isMethodNotAllowed());
      mvc.perform(post("/signup").contentType(MediaType.APPLICATION_JSON).content("{bad json"))
          .andExpect(status().isBadRequest());
      mvc.perform(get("/denied")).andExpect(status().isForbidden());

      assertThat(output)
          .contains("409 EMAIL_TAKEN")
          .contains("400 CARD_DECLINED")
          .contains("405 METHOD_NOT_ALLOWED")
          .contains("400 BAD_REQUEST")
          .contains("403 FORBIDDEN");
      assertThat(output.getOut().lines())
          .filteredOn(line -> line.contains("io.github.org4j.error.handler.ProblemDetailsAdvice"))
          .noneMatch(line -> line.contains("ERROR"));
    }

    @Test
    void serverErrorsLogAtErrorWithSingleStructuredSummaryAndException(CapturedOutput output)
        throws Exception {
      mvc.perform(get("/boom")).andExpect(status().isInternalServerError());

      assertThat(output)
          .contains("500 INTERNAL_ERROR | GET /boom")
          .contains("IllegalStateException: db password is hunter2")
          .doesNotContain("Unexpected error");
      assertThat(output.getOut().lines())
          .filteredOn(line -> line.contains("io.github.org4j.error.handler.ProblemDetailsAdvice"))
          .anyMatch(line -> line.contains("ERROR") && line.contains("500 INTERNAL_ERROR"));
    }
  }

  private static MockMvc mvc() {
    return mvc(Masking.empty());
  }

  private static MockMvc mvc(Masking masking) {
    LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
    validator.afterPropertiesSet();
    ResourceBundleMessageSource messages =
        new org.springframework.context.support.ResourceBundleMessageSource();
    messages.setBasename("messages/error");
    messages.setDefaultEncoding("UTF-8");
    messages.setFallbackToSystemLocale(false);
    messages.setAlwaysUseMessageFormat(true);
    ProblemDetailsAdvice advice = new ProblemDetailsAdvice(definitions(), masking);
    advice.setMessageSource(messages);
    return MockMvcBuilders.standaloneSetup(new Endpoints())
        .setControllerAdvice(new SecurityRefusalAdvice(advice), advice)
        .setValidator(validator)
        .build();
  }

  private static ErrorStarterProperties definitions() {
    YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
    yaml.setResources(new ClassPathResource("properties/error-exception.yaml"));
    Properties properties = yaml.getObject();
    properties.put("org4j.error.codes.EMAIL_TAKEN.http-code", "409");
    properties.put("org4j.error.codes.EMAIL_TAKEN.title", "email-taken");
    properties.put("org4j.error.codes.EMAIL_TAKEN.message-en", "{0} is already registered.");
    properties.put("org4j.error.codes.EMAIL_TAKEN.message-uz", "{0} allaqachon roʻyxatdan oʻtgan.");
    properties.put("org4j.error.codes.CARD_DECLINED.http-code", "400");
    properties.put("org4j.error.codes.CARD_DECLINED.title", "card-declined");
    properties.put("org4j.error.codes.CARD_DECLINED.is-loggable", "true");
    properties.put("org4j.error.codes.CARD_DECLINED.message-en", "Card {0} was declined.");
    return new Binder(new MapConfigurationPropertySource(properties))
        .bind(ErrorConstants.PROPERTIES_PREFIX, ErrorStarterProperties.class)
        .get();
  }
}
