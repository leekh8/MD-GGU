package com.mdggu.controller;

/**
 * 로그인, 토큰 갱신 응답 본문.
 *
 * <p>Refresh 토큰은 HttpOnly 쿠키로만 준다. 전에는 본문에도 실어서 HttpOnly 로 숨긴 뜻이
 * 없었다. 쓰이지 않던 csrfToken 도 뺐다(프론트는 없으면 건너뛴다).
 */
public record LoginResponse(String accessToken) {
}
