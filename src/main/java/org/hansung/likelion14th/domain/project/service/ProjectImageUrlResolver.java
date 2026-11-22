package org.hansung.likelion14th.domain.project.service;

import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.project.config.ProjectImageProperties;
import org.hansung.likelion14th.domain.project.exception.ProjectErrorCode;
import org.hansung.likelion14th.global.exception.BaseException;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

@Component
@RequiredArgsConstructor
public class ProjectImageUrlResolver {
    private final ProjectImageProperties properties;

    public String resolve(String objectKey) {
        if (objectKey == null) return null;
        if (properties.baseUrl() == null || properties.baseUrl().isBlank()) {
            throw new BaseException(ProjectErrorCode.IMAGE_BASE_URL_NOT_CONFIGURED);
        }
        return UriComponentsBuilder.fromUriString(properties.baseUrl())
                .pathSegment(objectKey.split("/", -1)).build().encode().toUriString();
    }
}
