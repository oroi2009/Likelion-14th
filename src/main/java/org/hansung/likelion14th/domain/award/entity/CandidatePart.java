package org.hansung.likelion14th.domain.award.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum CandidatePart {
    REP("대표"), VICE_REP("부대표"), PLAN("기획"), DESIGN("디자인"),
    FRONTEND("프론트엔드"), BACKEND("백엔드");

    private final String label;
}
