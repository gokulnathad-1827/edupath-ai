package com.edupath.edupathservice.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

class RestTemplateConfigTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(RestTemplateConfig.class);

    @Test
    void defaultRestTemplateStays5sAnd10sAndAiProxyDefaultsTo5sAnd300s() {
        contextRunner.run(context -> {
            RestTemplate defaultTemplate = context.getBean(RestTemplate.class);
            RestTemplate aiTemplate = context.getBean("aiProxyRestTemplate", RestTemplate.class);

            assertNotSame(defaultTemplate, aiTemplate);

            SimpleClientHttpRequestFactory defaultFactory =
                    (SimpleClientHttpRequestFactory) defaultTemplate.getRequestFactory();
            SimpleClientHttpRequestFactory aiFactory =
                    (SimpleClientHttpRequestFactory) aiTemplate.getRequestFactory();

            assertEquals(5000, ReflectionTestUtils.getField(defaultFactory, "connectTimeout"));
            assertEquals(10000, ReflectionTestUtils.getField(defaultFactory, "readTimeout"));

            assertEquals(5000, ReflectionTestUtils.getField(aiFactory, "connectTimeout"));
            assertEquals(300000, ReflectionTestUtils.getField(aiFactory, "readTimeout"));
        });
    }

    @Test
    void aiProxyRestTemplateRespectsOverriddenTimeoutsWithoutChangingDefaultBean() {
        contextRunner
                .withPropertyValues(
                        "ai.service.connect-timeout-ms=2500",
                        "ai.service.read-timeout-ms=120000"
                )
                .run(context -> {
                    RestTemplate defaultTemplate = context.getBean(RestTemplate.class);
                    RestTemplate aiTemplate = context.getBean("aiProxyRestTemplate", RestTemplate.class);

                    SimpleClientHttpRequestFactory defaultFactory =
                            (SimpleClientHttpRequestFactory) defaultTemplate.getRequestFactory();
                    SimpleClientHttpRequestFactory aiFactory =
                            (SimpleClientHttpRequestFactory) aiTemplate.getRequestFactory();

                    assertEquals(5000, ReflectionTestUtils.getField(defaultFactory, "connectTimeout"));
                    assertEquals(10000, ReflectionTestUtils.getField(defaultFactory, "readTimeout"));

                    assertEquals(2500, ReflectionTestUtils.getField(aiFactory, "connectTimeout"));
                    assertEquals(120000, ReflectionTestUtils.getField(aiFactory, "readTimeout"));
                });
    }
}
