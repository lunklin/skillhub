package com.iflytek.skillhub.service.governance.ingest;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(GovernanceIngestSettings.class)
public class GovernanceIngestConfig {}
