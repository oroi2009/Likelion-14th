package org.hansung.likelion14th.domain.rollingpaper.dto.request;

import jakarta.validation.constraints.Size;
import org.hansung.likelion14th.domain.member.entity.Part;

public record SearchRecipientsRequest(@Size(max = 50) String keyword, Part part) {}
