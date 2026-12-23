package com.mdggu;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mdggu.repository.DocumentRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 전체 컨텍스트(실제 보안 설정, JWT, JPA)를 메모리 DB 로 띄워 공격 경로를 끝까지 따라간다.
 * 컨텍스트가 뜨는 것 자체도 검사다. 이 저장소는 import 한 줄이 빠져 2년간 컴파일이 안 됐다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:mdggu;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "jwt.secret=integration-test-secret-0123456789-abcdefghij",
        "frontend.url=http://localhost:5173",
        "python.url=http://localhost:5000",
        "app.max-request-bytes=4096"
})
@DisplayName("보안 통합 테스트")
class SecurityIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired DocumentRepository documentRepository;

    static final String PASSWORD = "password-1234";

    private String json(Object o) throws Exception {
        return objectMapper.writeValueAsString(o);
    }

    private String newEmail() {
        return "u" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    }

    /** 가입하고 로그인해서 Access 토큰과 Refresh 쿠키를 돌려준다 */
    private record Session(String email, String accessToken, Cookie refreshCookie) {
        String bearer() {
            return "Bearer " + accessToken;
        }
    }

    private Session signUpAndLogin() throws Exception {
        String email = newEmail();
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", PASSWORD))))
                .andExpect(status().isOk());
        return login(email, PASSWORD);
    }

    private Session login(String email, String password) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        String access = objectMapper.readTree(r.getResponse().getContentAsString()).at("/data/accessToken").asText();
        Cookie refresh = r.getResponse().getCookie("refreshToken");
        assertThat(refresh).isNotNull();
        return new Session(email, access, refresh);
    }

    private long createDocument(Session s, String title, String content) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/documents").header(HttpHeaders.AUTHORIZATION, s.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("title", title, "content", content))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    @Test
    @DisplayName("남의 문서는 조회, 수정, 삭제, 최적화 저장 전부 404 이고 내용과 소유자가 그대로다")
    void documentsAreIsolatedBetweenUsers() throws Exception {
        Session alice = signUpAndLogin();
        Session mallory = signUpAndLogin();
        long docId = createDocument(alice, "alice doc", "secret [link](https://example.com)");

        mockMvc.perform(get("/api/v1/documents/" + docId).header(HttpHeaders.AUTHORIZATION, mallory.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/v1/documents/" + docId).header(HttpHeaders.AUTHORIZATION, mallory.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("title", "pwned", "content", "pwned"))))
                .andExpect(status().isNotFound());
        // 전에는 이 경로가 소유자 확인 없이 저장하면서 소유자를 부른 사람으로 바꿨다
        mockMvc.perform(post("/api/v1/optimize/" + docId).header(HttpHeaders.AUTHORIZATION, mallory.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/v1/documents/" + docId).header(HttpHeaders.AUTHORIZATION, mallory.bearer()))
                .andExpect(status().isNotFound());
        // 전에는 본문의 id 로 남의 문서를 덮어쓸 수 있었다
        mockMvc.perform(post("/api/v1/documents").header(HttpHeaders.AUTHORIZATION, mallory.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("id", docId, "username", alice.email(), "title", "pwned", "content", "pwned"))))
                .andExpect(status().isOk());

        var doc = documentRepository.findById(docId).orElseThrow();
        assertThat(doc.getTitle()).isEqualTo("alice doc");
        assertThat(doc.getUsername()).isEqualTo(alice.email());

        mockMvc.perform(get("/api/v1/documents/" + docId).header(HttpHeaders.AUTHORIZATION, alice.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("alice doc"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty());
        mockMvc.perform(post("/api/v1/optimize/" + docId).header(HttpHeaders.AUTHORIZATION, alice.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refs[0]").value("[1] link - https://example.com"));
        mockMvc.perform(get("/api/v1/documents").header(HttpHeaders.AUTHORIZATION, mallory.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.title == 'alice doc')]").isEmpty());
    }

    @Test
    @DisplayName("Refresh 토큰은 Bearer 로 못 쓰고, Access 토큰은 갱신에 못 쓴다")
    void tokenTypesAreEnforced() throws Exception {
        Session s = signUpAndLogin();

        mockMvc.perform(get("/api/v1/documents").header(HttpHeaders.AUTHORIZATION, "Bearer " + s.refreshCookie().getValue()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refreshToken", s.accessToken())))
                .andExpect(status().isUnauthorized());

        MvcResult r = mockMvc.perform(post("/api/v1/auth/refresh").cookie(s.refreshCookie()))
                .andExpect(status().isOk())
                .andReturn();
        String newAccess = objectMapper.readTree(r.getResponse().getContentAsString()).at("/data/accessToken").asText();
        mockMvc.perform(get("/api/v1/documents").header(HttpHeaders.AUTHORIZATION, "Bearer " + newAccess))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("GET /me 는 해시를 안 내보내고, 예전 프론트처럼 해시를 그대로 돌려보내도 비밀번호가 안 바뀐다")
    void profileUpdateDoesNotTouchPasswordByAccident() throws Exception {
        Session s = signUpAndLogin();

        MvcResult me = mockMvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, s.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.password").doesNotExist())
                .andReturn();
        JsonNode user = objectMapper.readTree(me.getResponse().getContentAsString()).get("data");

        // 예전 MyPage 는 {...user, email, username} 를 보냈고, 그 user 에 해시가 "password" 로 들어 있었다
        mockMvc.perform(put("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, s.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("id", user.get("id").asLong(), "email", s.email(),
                                "username", "newnick" + user.get("id").asLong(),
                                "password", "$2a$10$abcdefghijklmnopqrstuuABCDEFGHIJKLMNOPQRSTUVWXYZ012", "role", "ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("USER"));

        login(s.email(), PASSWORD);
    }

    @Test
    @DisplayName("비밀번호 변경은 지금 비밀번호가 있어야 하고, 바꾼 뒤에는 새 비밀번호로만 들어간다")
    void passwordChangeRequiresCurrentPassword() throws Exception {
        Session s = signUpAndLogin();

        mockMvc.perform(put("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, s.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("newPassword", "brand-new-pass"))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, s.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("newPassword", "brand-new-pass", "currentPassword", PASSWORD))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", s.email(), "password", PASSWORD))))
                .andExpect(status().isUnauthorized());
        login(s.email(), "brand-new-pass");
    }

    @Test
    @DisplayName("탈퇴하면 문서도 지워지고, 남은 Access 토큰은 더 쓰지 못한다")
    void accountDeletionRemovesDocumentsAndInvalidatesTokens() throws Exception {
        Session s = signUpAndLogin();
        createDocument(s, "to be removed", "x");

        mockMvc.perform(delete("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, s.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("currentPassword", "wrong-password"))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(delete("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, s.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("currentPassword", PASSWORD))))
                .andExpect(status().isOk());

        assertThat(documentRepository.findAllByUsername(s.email())).isEmpty();
        mockMvc.perform(get("/api/v1/documents").header(HttpHeaders.AUTHORIZATION, s.bearer()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(s.refreshCookie()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("탈퇴 뒤 같은 이메일로 다시 가입해도 예전 토큰은 새 계정에 통하지 않는다")
    void oldTokensDoNotWorkForReRegisteredAccount() throws Exception {
        Session old = signUpAndLogin();
        mockMvc.perform(delete("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, old.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("currentPassword", PASSWORD))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", old.email(), "password", "another-pass-99"))))
                .andExpect(status().isOk());
        Session fresh = login(old.email(), "another-pass-99");
        createDocument(fresh, "new owner doc", "x");

        mockMvc.perform(get("/api/v1/documents").header(HttpHeaders.AUTHORIZATION, old.bearer()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(old.refreshCookie()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/documents").header(HttpHeaders.AUTHORIZATION, fresh.bearer()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("비밀번호를 바꾸면 그 전에 나간 Access, Refresh 토큰을 받지 않는다")
    void passwordChangeRevokesOldTokens() throws Exception {
        Session s = signUpAndLogin();
        mockMvc.perform(put("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, s.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("newPassword", "rotated-pass-1", "currentPassword", PASSWORD))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/documents").header(HttpHeaders.AUTHORIZATION, s.bearer()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(s.refreshCookie()))
                .andExpect(status().isUnauthorized());

        Session again = login(s.email(), "rotated-pass-1");
        mockMvc.perform(get("/api/v1/documents").header(HttpHeaders.AUTHORIZATION, again.bearer()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("공개 경로와 관리자 경로, 본문 상한")
    void publicAdminAndLimits() throws Exception {
        mockMvc.perform(get("/health")).andExpect(status().isOk());
        mockMvc.perform(get("/status")).andExpect(status().isUnauthorized());
        Session s = signUpAndLogin();
        mockMvc.perform(get("/status").header(HttpHeaders.AUTHORIZATION, s.bearer())).andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/optimize").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("content", "# 제목\n배포 중 에러."))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary").isNotEmpty());
        mockMvc.perform(post("/api/v1/optimize").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("content", "x".repeat(5000)))))
                .andExpect(status().isPayloadTooLarge());
        mockMvc.perform(get("/api/v1/documents").header(HttpHeaders.AUTHORIZATION, "Bearer not.a.token"))
                .andExpect(status().isUnauthorized());
    }
}
