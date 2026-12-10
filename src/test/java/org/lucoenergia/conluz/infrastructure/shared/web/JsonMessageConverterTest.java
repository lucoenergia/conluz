package org.lucoenergia.conluz.infrastructure.shared.web;

import org.junit.jupiter.api.Test;
import org.lucoenergia.conluz.infrastructure.shared.BaseIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spring MVC reads requests and writes responses with Jackson 3 only, through the mapper Spring Boot configures from
 * the application's properties (#679).
 */
class JsonMessageConverterTest extends BaseIntegrationTest {

    @Autowired
    private RequestMappingHandlerAdapter handlerAdapter;
    @Autowired
    private JsonMapper applicationMapper;

    @Test
    void everyJsonConverterIsJackson3sWithTheApplicationMapper() {
        List<HttpMessageConverter<?>> converters = handlerAdapter.getMessageConverters();

        // Spring Data's projecting converter is one of them
        assertThat(converters).filteredOn(JacksonJsonHttpMessageConverter.class::isInstance)
                .isNotEmpty()
                .allSatisfy(converter -> assertThat(((JacksonJsonHttpMessageConverter) converter).getMapper())
                        .isSameAs(applicationMapper));
        assertThat(converters).extracting(converter -> converter.getClass().getSimpleName())
                .noneMatch(name -> name.contains("Jackson2") || name.contains("Gson"));
    }

    @Test
    void theApplicationMapperRefusesUnknownPropertiesAndDetectsConstructorParameterNames() {
        assertThat(applicationMapper.isEnabled(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)).isTrue();
        // As Spring Boot's Jackson 2 mapper did, which use-jackson2-defaults alone does not restore
        assertThat(applicationMapper.isEnabled(MapperFeature.DETECT_PARAMETER_NAMES)).isTrue();
    }
}
