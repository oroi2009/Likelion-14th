package org.hansung.likelion14th.global.security;

/** 인증된 계정 ID. 행사 역할은 Member에서 별도로 확인한다. */
public record LoginUser(Long userId) {}
