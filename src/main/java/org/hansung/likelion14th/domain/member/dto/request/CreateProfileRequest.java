package org.hansung.likelion14th.domain.member.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.member.entity.Part;

public record CreateProfileRequest(
        @NotBlank @Size(max = 50) String displayName,
        @NotNull MemberRole role,
        Part part
) {}
