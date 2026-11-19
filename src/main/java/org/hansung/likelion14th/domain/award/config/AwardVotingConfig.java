package org.hansung.likelion14th.domain.award.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(AwardVotingProperties.class)
public class AwardVotingConfig {}
