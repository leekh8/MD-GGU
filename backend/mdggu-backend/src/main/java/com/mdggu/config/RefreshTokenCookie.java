package com.mdggu.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Set;

/**
 * Refresh 토큰 쿠키의 속성을 한곳에서 정한다.
 *
 * <ul>
 *   <li>HttpOnly: 스크립트가 못 읽는다</li>
 *   <li>Secure: 기본 켬. https 가 아닌 곳으로는 안 나간다(localhost 는 브라우저가 예외로 둔다)</li>
 *   <li>SameSite: 기본 None. 프론트와 백엔드가 서로 다른 onrender.com 하위 도메인이라
 *       브라우저가 cross-site 로 본다(onrender.com 은 Public Suffix List 에 있다).
 *       Lax 면 XHR 로 쿠키가 안 가서 토큰 갱신이 실패한다.</li>
 *   <li>Path: /api/v1/auth. 문서 API 요청마다 쿠키가 따라가지 않게 좁혔다.</li>
 * </ul>
 */
@Component
public class RefreshTokenCookie {

    public static final String NAME = "refreshToken";
    public static final String PATH = "/api/v1/auth";
    /** 예전 판이 Path=/ 로 심은 쿠키. 로그아웃 때 같이 지운다. */
    static final String LEGACY_PATH = "/";

    private static final Set<String> SAME_SITE_VALUES = Set.of("Strict", "Lax", "None");

    private final boolean secure;
    private final String sameSite;

    public RefreshTokenCookie(@Value("${auth.cookie.secure:true}") boolean secure,
                              @Value("${auth.cookie.same-site:None}") String sameSite) {
        String normalized = sameSite == null ? "" : sameSite.trim();
        normalized = normalized.isEmpty() ? "" :
                normalized.substring(0, 1).toUpperCase() + normalized.substring(1).toLowerCase();
        if (!SAME_SITE_VALUES.contains(normalized)) {
            throw new IllegalStateException("auth.cookie.same-site must be one of Strict, Lax, None");
        }
        if ("None".equals(normalized) && !secure) {
            // 브라우저가 Secure 없는 SameSite=None 쿠키를 버린다
            throw new IllegalStateException("auth.cookie.same-site=None requires auth.cookie.secure=true");
        }
        this.secure = secure;
        this.sameSite = normalized;
    }

    public ResponseCookie issue(String token, Duration maxAge) {
        return base(token, PATH).maxAge(maxAge).build();
    }

    /** 현재 경로와 예전 경로의 쿠키를 둘 다 지우는 Set-Cookie 값들 */
    public List<ResponseCookie> clear() {
        return List.of(
                base("", PATH).maxAge(Duration.ZERO).build(),
                base("", LEGACY_PATH).maxAge(Duration.ZERO).build());
    }

    private ResponseCookie.ResponseCookieBuilder base(String value, String path) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite(sameSite)
                .path(path);
    }
}
