package com.iflytek.skillhub.controller.governance.ingest;

import com.iflytek.skillhub.service.governance.ingest.GovernanceIngestConfig;
import com.iflytek.skillhub.service.governance.ingest.GovernanceIngestSettings;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class GovernanceIngestDefaultsTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(GovernanceIngestConfig.class);

    @Test
    void leavesIntakeDisabledUntilExplicitlyConfigured() {
        context.run(application -> {
            assertThat(application).hasNotFailed();
            assertThat(application.getBean(GovernanceIngestSettings.class).ingest().enabled()).isFalse();
        });
    }

    @Test
    void enabledIntakeRequiresTrustedDeploymentRegistry() {
        context.withPropertyValues("skillhub.governance.ingest.enabled=true")
                .run(application -> assertThat(application).hasFailed());
    }
}
