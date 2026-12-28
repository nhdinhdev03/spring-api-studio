package io.github.nhdinhdev03.apistudio.autoconfigure;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import io.github.nhdinhdev03.apistudio.web.StudioController;

import static org.assertj.core.api.Assertions.assertThat;

class ApiStudioAutoConfigurationTest {

    private final WebApplicationContextRunner contextRunner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ApiStudioAutoConfiguration.class));

    @Test
    void backsOffWhenDisabled() {
        contextRunner
                .withPropertyValues("spring.api-studio.enabled=false")
                .run(ctx -> assertThat(ctx).doesNotHaveBean(StudioController.class));
    }
}
