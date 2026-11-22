package org.hansung.likelion14th.domain.project.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(ProjectVotingProperties.class)
public class ProjectVotingConfig {}
