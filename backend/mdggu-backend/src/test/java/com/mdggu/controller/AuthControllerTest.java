package com.mdggu.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mdggu.config.RefreshTokenCookie;
import com.mdggu.config.SecurityConfig;
import com.mdggu.config.TokenProvider;
import com.mdggu.model.User;
import com.mdggu.model.UserRole;
import com.mdggu.security.LoginAttemptService;
import com.mdggu.service.CustomUserDetailsService;
import com.mdggu.service.UserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = AuthController.class, properties = "frontend.url=http://localhost:5173")
@Import({SecurityConfig.class, LoginAttemptService.class, RefreshTokenCookie.class})
@DisplayName("AuthController 테스트")
class AuthControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    @MockBean UserService userService;
    @MockBean TokenProvider tokenProvider;
    @MockBean AuthenticationManager authenticationManager;
    @MockBean CustomUserDetailsService customUserDetailsService;

    private String json(Object o) throws Exception {
        return objectMapper.writeValueAsString(o);
    }

    // ── 회원가입 ────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("POST /register - 정상 가입")
    void register_success() throws Exception {
        given(userService.checkIfUserExist(anyString())).willReturn(false);

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "new@example.com", "password", "password123"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
        then(userService).should().registerNewUser("new@example.com", "password123");
    }

    @Test
    @DisplayName("POST /register - 중복 이메일")
    void register_duplicateEmail_badRequest() throws Exception {
        given(userService.checkIfUserExist("dupe@example.com")).willReturn(true);

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "dupe@example.com", "password", "password123"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    @DisplayName("POST /register - 비밀번호 8자 미만, 이메일 형식 오류, 빈 본문은 400 (전에는 빈 본문이 500)")
    void register_invalidInput_badRequest() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "test@example.com", "password", "short"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "not-an-email", "password", "password123"))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        then(userService).should(never()).registerNewUser(anyString(), anyString());
    }

    @Test
    @DisplayName("POST /register - 서버 오류여도 예외 메시지를 응답에 싣지 않는다")
    void register_serverError_doesNotLeakMessage() throws Exception {
        given(userService.checkIfUserExist(anyString())).willReturn(false);
        given(userService.registerNewUser(anyString(), anyString()))
                .willThrow(new IllegalStateException("could not execute statement; SQL [insert into users ...]"));

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "x@example.com", "password", "password123"))))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("An unexpected error occurred."))
                .andExpect(content().string(not(containsString("SQL"))));
    }

    // ── 로그인 ──────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("POST /login - 성공하면 Access 토큰은 본문, Refresh 토큰은 HttpOnly 쿠키로만 준다")
    void login_success() throws Exception {
        var principal = new org.springframework.security.core.userdetails.User(
                "test@example.com", "", List.of(new SimpleGrantedAuthority("USER")));
        given(authenticationManager.authenticate(any())).willReturn(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        given(tokenProvider.generateAccessToken(any())).willReturn("access.token.here");
        given(tokenProvider.generateRefreshToken(any())).willReturn("refresh.token.here");
        given(tokenProvider.getRefreshTokenLifetime()).willReturn(Duration.ofDays(7));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "test@example.com", "password", "password123"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.accessToken").value("access.token.here"))
                .andExpect(jsonPath("$.data.refreshToken").doesNotExist())
                .andExpect(content().string(not(containsString("refresh.token.here"))))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, allOf(
                        org.hamcrest.Matchers.startsWith("refreshToken=refresh.token.here"),
                        containsString("HttpOnly"),
                        containsString("Secure"),
                        containsString("SameSite=None"),
                        containsString("Path=/api/v1/auth"))));
    }

    @Test
    @DisplayName("POST /login - 잘못된 자격증명은 401 (전에는 메시지 파일이 없어 500)")
    void login_badCredentials_unauthorized() throws Exception {
        given(authenticationManager.authenticate(any()))
                .willThrow(new BadCredentialsException("bad credentials"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "wrong@example.com", "password", "wrong"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Invalid email or password"));
    }

    @Test
    @DisplayName("POST /login - 같은 이메일로 5번 틀리면 6번째는 맞아도 429")
    void login_bruteForce_isThrottled() throws Exception {
        given(authenticationManager.authenticate(any()))
                .willThrow(new BadCredentialsException("bad credentials"));
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("email", "victim@example.com", "password", "guess" + i))))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "Victim@Example.com", "password", "right-password"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.data.retryAfterSeconds").isNumber());

        // 막힌 동안은 비밀번호 확인 자체를 하지 않는다
        then(authenticationManager).should(times(5)).authenticate(any());
    }

    // ── 토큰 갱신, 로그아웃 ───────────────────────────────────────────────────────

    @Test
    @DisplayName("POST /refresh - 쿠키가 없거나 맞지 않으면 401 과 함께 쿠키를 지운다")
    void refresh_invalid_unauthorized() throws Exception {
        given(tokenProvider.resolveToken(any(), eq("refreshToken"))).willReturn("bad");
        given(tokenProvider.getValidSubject("bad", TokenProvider.REFRESH)).willReturn(java.util.Optional.empty());

        mockMvc.perform(post("/api/v1/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().stringValues(HttpHeaders.SET_COOKIE, hasItem(containsString("Max-Age=0"))));
    }

    @Test
    @DisplayName("POST /logout - 지금 경로와 예전 경로의 쿠키를 둘 다 지운다")
    void logout_clearsCookies() throws Exception {
        mockMvc.perform(post("/api/v1/auth/logout"))
                .andExpect(status().isOk())
                .andExpect(header().stringValues(HttpHeaders.SET_COOKIE, iterableWithSize(2)));
    }

    // ── 내 정보 ──────────────────────────────────────────────────────────────────

    @Test
    @WithMockUser(username = "test@example.com", authorities = "USER")
    @DisplayName("GET /me - 비밀번호 해시를 내보내지 않는다")
    void getMyInfo_doesNotExposePasswordHash() throws Exception {
        User user = new User();
        user.setId(7L);
        user.setEmail("test@example.com");
        user.setUsername("testuser");
        user.setPassword("$2a$10$secretHashValue");
        user.setRole(UserRole.USER);
        given(userService.getCurrentUser()).willReturn(user);

        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value("test@example.com"))
                .andExpect(jsonPath("$.data.role").value("USER"))
                .andExpect(jsonPath("$.data.password").doesNotExist())
                .andExpect(content().string(not(containsString("secretHashValue"))));
    }

    @Test
    @DisplayName("GET /me - 미인증이면 401")
    void getMyInfo_unauthenticated() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized());
    }
}
