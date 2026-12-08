package io.github.org4j.error;

import static java.util.stream.Collectors.toSet;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.org4j.error.constant.ErrorConstants;
import io.github.org4j.error.exception.StatusThrowable;
import io.github.org4j.error.property.ErrorStarterProperties;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.util.ClassUtils;

/**
 * The check every service runs in a unit test: each error it throws has a status, a title and a
 * message in English, Russian and Uzbek with the same placeholders, and no definition is left over.
 *
 * {@snippet :
 * @Test
 * void everyErrorIsDefined() {
 *   ErrorDefinitions.assertComplete("com.example.partner");
 * }
 * }
 */
public final class ErrorDefinitions {

  /** Where services keep their definitions. */
  public static final String DEFINITIONS = "classpath*:properties/*-exception.yaml";

  private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\d+}");

  private ErrorDefinitions() {}

  /** Checks every {@link StatusThrowable} enum under the package against the services' files. */
  public static void assertComplete(String basePackage) {
    assertComplete(basePackage, DEFINITIONS);
  }

  /** Checks every {@link StatusThrowable} enum under the package against the files given. */
  public static void assertComplete(String basePackage, String locationPattern) {
    Map<String, ErrorStarterProperties.ErrorDefinition> definitions =
        definitions(locationPattern).codes();
    TreeSet<String> thrown = new TreeSet<>();
    for (StatusThrowable status : statuses(basePackage)) {
      String type = status.getType();
      thrown.add(type);
      ErrorStarterProperties.ErrorDefinition definition = definitions.get(type);
      assertThat(definition).as(type).isNotNull();
      assertThat(definition.httpCode()).as(type).isBetween(400, 599);
      assertThat(definition.title()).as(type).isNotBlank();
      for (String message :
          new String[] {definition.messageEn(), definition.messageRu(), definition.messageUz()}) {
        assertThat(message).as(type).isNotBlank();
        assertThat(placeholders(message)).as(type).isEqualTo(placeholders(definition.messageEn()));
      }
    }
    assertThat(definitions.keySet()).as("definitions nobody throws").isSubsetOf(thrown);
  }

  private static ErrorStarterProperties definitions(String locationPattern) {
    try {
      YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
      yaml.setResources(new PathMatchingResourcePatternResolver().getResources(locationPattern));
      return new Binder(new MapConfigurationPropertySource(yaml.getObject()))
          .bind(ErrorConstants.PROPERTIES_PREFIX, ErrorStarterProperties.class)
          .orElseGet(() -> new ErrorStarterProperties(Map.of()));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static List<StatusThrowable> statuses(String basePackage) {
    // An enum whose constants have bodies compiles to an abstract class, which the default
    // filter (concrete classes only) would skip.
    var scanner =
        new ClassPathScanningCandidateComponentProvider(false) {
          @Override
          protected boolean isCandidateComponent(AnnotatedBeanDefinition definition) {
            return definition.getMetadata().isIndependent();
          }
        };
    scanner.addIncludeFilter(new AssignableTypeFilter(StatusThrowable.class));
    ArrayList<StatusThrowable> statuses = new ArrayList<>();
    for (BeanDefinition candidate : scanner.findCandidateComponents(basePackage)) {
      Class<?> type = ClassUtils.resolveClassName(candidate.getBeanClassName(), null);
      if (type.isEnum()) {
        statuses.addAll(Arrays.asList((StatusThrowable[]) type.getEnumConstants()));
      }
    }
    assertThat(statuses).as("StatusThrowable enums under " + basePackage).isNotEmpty();
    return statuses;
  }

  private static Set<String> placeholders(String message) {
    return PLACEHOLDER.matcher(message).results().map(MatchResult::group).collect(toSet());
  }
}
