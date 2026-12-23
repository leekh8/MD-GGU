package com.mdggu.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mdggu.config.SecurityConfig;
import com.mdggu.config.TokenProvider;
import com.mdggu.model.Document;
import com.mdggu.service.CustomUserDetailsService;
import com.mdggu.service.DocumentService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 실제 SecurityConfig 를 올려서 본다. 전에는 스프링 기본 보안 설정으로 돌아서
 * 운영 규칙(401 응답, 허용 경로)을 검사하지 못했다.
 */
@WebMvcTest(controllers = DocumentController.class, properties = "frontend.url=http://localhost:5173")
@Import(SecurityConfig.class)
@DisplayName("DocumentController 테스트")
class DocumentControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    @MockBean DocumentService documentService;
    @MockBean TokenProvider tokenProvider;
    @MockBean CustomUserDetailsService customUserDetailsService;

    private Document sampleDocument(Long id, String username) {
        Document doc = new Document();
        doc.setId(id);
        doc.setTitle("테스트 문서");
        doc.setContent("# 테스트\n내용입니다.");
        doc.setUsername(username);
        return doc;
    }

    private String json(Object o) throws Exception {
        return objectMapper.writeValueAsString(o);
    }

    @Test
    @WithMockUser(username = "test@example.com", authorities = "USER")
    @DisplayName("GET /documents - 내 문서 목록 반환")
    void getAllDocuments_returnsUserDocuments() throws Exception {
        given(documentService.findAllDocumentsByCurrentUser())
                .willReturn(List.of(sampleDocument(1L, "test@example.com")));

        mockMvc.perform(get("/api/v1/documents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("테스트 문서"));
    }

    @Test
    @DisplayName("GET /documents - 미인증 시 401 (전에는 403 이라 프론트가 토큰 갱신을 안 했다)")
    void getAllDocuments_unauthenticated_returns401() throws Exception {
        mockMvc.perform(get("/api/v1/documents"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "test@example.com", authorities = "USER")
    @DisplayName("GET /documents/{id} - 내 문서면 200, 아니면 404")
    void getDocumentById() throws Exception {
        given(documentService.findOwnedDocument(1L)).willReturn(Optional.of(sampleDocument(1L, "test@example.com")));
        given(documentService.findOwnedDocument(2L)).willReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/documents/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));
        mockMvc.perform(get("/api/v1/documents/2"))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "test@example.com", authorities = "USER")
    @DisplayName("POST /documents - 본문의 id, username 은 무시하고 제목과 내용만 쓴다")
    void createDocument_ignoresIdAndOwnerInBody() throws Exception {
        given(documentService.createDocument(anyString(), anyString()))
                .willReturn(sampleDocument(5L, "test@example.com"));

        mockMvc.perform(post("/api/v1/documents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("id", 1, "username", "victim@example.com",
                                "title", "제목", "content", "내용"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(5));

        then(documentService).should().createDocument("제목", "내용");
    }

    @Test
    @WithMockUser(username = "test@example.com", authorities = "USER")
    @DisplayName("POST /documents - 제목이 비거나 너무 길면 400")
    void createDocument_validation() throws Exception {
        mockMvc.perform(post("/api/v1/documents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("title", " ", "content", "x"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
        mockMvc.perform(post("/api/v1/documents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("title", "t".repeat(256), "content", "x"))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/documents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Malformed request"));

        then(documentService).should(never()).createDocument(anyString(), anyString());
    }

    @Test
    @WithMockUser(username = "test@example.com", authorities = "USER")
    @DisplayName("PUT, DELETE /documents/{id} - 내 문서가 아니면 404")
    void updateAndDelete_notOwner_returns404() throws Exception {
        given(documentService.updateOwnedDocument(eq(1L), anyString(), anyString())).willReturn(Optional.empty());
        given(documentService.deleteOwnedDocument(1L)).willReturn(false);

        mockMvc.perform(put("/api/v1/documents/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("title", "t", "content", "c"))))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/v1/documents/1"))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "test@example.com", authorities = "USER")
    @DisplayName("DELETE /documents/{id} - 내 문서 삭제 성공")
    void deleteDocument_owner_success() throws Exception {
        given(documentService.deleteOwnedDocument(1L)).willReturn(true);

        mockMvc.perform(delete("/api/v1/documents/1"))
                .andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "test@example.com", authorities = "USER")
    @DisplayName("GET /documents/abc - 숫자가 아닌 id 는 400")
    void nonNumericId_returns400() throws Exception {
        mockMvc.perform(get("/api/v1/documents/abc"))
                .andExpect(status().isBadRequest());
    }
}
