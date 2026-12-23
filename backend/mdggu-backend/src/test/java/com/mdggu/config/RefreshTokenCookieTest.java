package com.mdggu.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseCookie;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

@DisplayName("RefreshTokenCookie 단위 테스트")
class RefreshTokenCookieTest {

    @Test
    @DisplayName("기본값은 HttpOnly, Secure, SameSite=None, Path=/api/v1/auth")
    void defaults() {
        String header = new RefreshTokenCookie(true, "None").issue("tok", Duration.ofDays(7)).toString();
        assertThat(header)
                .startsWith("refreshToken=tok")
                .contains("Path=/api/v1/auth")
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=None")
                .contains("Max-Age=604800");
    }

    @Test
    @DisplayName("SameSite 값은 대소문자를 맞춰 받는다")
    void normalizesSameSite() {
        assertThat(new RefreshTokenCookie(false, "lax").issue("t", Duration.ofMinutes(1)).toString())
                .contains("SameSite=Lax")
                .doesNotContain("Secure");
    }

    @Test
    @DisplayName("SameSite=None 에 Secure 가 없거나 모르는 값이면 기동에서 막는다")
    void rejectsInvalidSettings() {
        assertThatThrownBy(() -> new RefreshTokenCookie(false, "None")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new RefreshTokenCookie(true, "whatever")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new RefreshTokenCookie(true, "")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("지울 때 지금 경로와 예전 경로(/) 를 둘 다 지운다")
    void clearsBothPaths() {
        List<ResponseCookie> cleared = new RefreshTokenCookie(true, "None").clear();
        assertThat(cleared).extracting(ResponseCookie::getPath).containsExactly("/api/v1/auth", "/");
        assertThat(cleared).allSatisfy(c -> assertThat(c.getMaxAge()).isEqualTo(Duration.ZERO));
    }
}
