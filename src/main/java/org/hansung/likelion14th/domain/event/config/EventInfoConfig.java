package org.hansung.likelion14th.domain.event.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(EventInfoProperties.class)
public class EventInfoConfig {}
