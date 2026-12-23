// 문서 관련 비즈니스 로직
package com.mdggu.service;

import com.mdggu.model.Document;
import com.mdggu.repository.DocumentRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * 문서 읽기, 쓰기는 전부 "지금 로그인한 사용자의 문서" 로만 한다.
 *
 * <p>전에는 id 로 찾은 뒤 컨트롤러가 소유자를 따로 비교했고, 최적화 저장
 * (POST /api/v1/optimize/{id}) 은 그 비교가 빠져 있었다. 게다가 저장할 때마다 소유자를
 * 지금 사용자로 덮어써서, 남의 문서 id 로 최적화를 부르면 그 문서가 내 것이 됐다.
 * 이제 소유자는 만들 때 한 번만 정하고, 조회 쿼리에 소유자 조건을 넣는다.
 */
@Service
public class DocumentService {
    /** refs, emojis 는 @ElementCollection 의 varchar(255) 칸에 들어간다. 넘으면 저장이 실패했다 */
    static final int MAX_ELEMENT_CHARS = 255;
    static final int MAX_ELEMENTS = 50;

    @Autowired
    private DocumentRepository documentRepository;

    @Transactional(readOnly = true)
    public List<Document> findAllDocumentsByCurrentUser() {
        return documentRepository.findAllByUsername(currentUsername());
    }

    @Transactional(readOnly = true)
    public Optional<Document> findOwnedDocument(Long id) {
        return documentRepository.findByIdAndUsername(id, currentUsername());
    }

    @Transactional
    public Document createDocument(String title, String content) {
        Document document = new Document();
        document.setTitle(title);
        document.setContent(content);
        document.setUsername(currentUsername());
        return documentRepository.save(document);
    }

    @Transactional
    public Optional<Document> updateOwnedDocument(Long id, String title, String content) {
        return documentRepository.findByIdAndUsername(id, currentUsername())
                .map(document -> {
                    document.setTitle(title);
                    document.setContent(content);
                    return documentRepository.save(document);
                });
    }

    @Transactional
    public boolean deleteOwnedDocument(Long id) {
        return documentRepository.findByIdAndUsername(id, currentUsername())
                .map(document -> {
                    documentRepository.delete(document);
                    return true;
                })
                .orElse(false);
    }

    /** 최적화 결과를 내 문서에 반영한다. 남의 문서면 빈 값 */
    @Transactional
    @SuppressWarnings("unchecked")
    public Optional<Document> applyOptimization(Long id, Function<String, Map<String, Object>> optimizer) {
        return documentRepository.findByIdAndUsername(id, currentUsername())
                .map(document -> {
                    Map<String, Object> result = optimizer.apply(
                            document.getContent() == null ? "" : document.getContent());
                    document.setSummary((String) result.get("summary"));
                    document.setEmojis(fitColumn((List<String>) result.get("emojis")));
                    document.setRefs(fitColumn((List<String>) result.get("refs")));
                    return documentRepository.save(document);
                });
    }

    static List<String> fitColumn(List<String> values) {
        List<String> out = new ArrayList<>();
        if (values == null) {
            return out;
        }
        for (String v : values) {
            if (out.size() >= MAX_ELEMENTS) {
                break;
            }
            if (v != null) {
                out.add(v.length() > MAX_ELEMENT_CHARS ? v.substring(0, MAX_ELEMENT_CHARS - 1) + "…" : v);
            }
        }
        return out;
    }

    private String currentUsername() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            throw new AuthenticationCredentialsNotFoundException("User is not authenticated");
        }
        return authentication.getName();
    }
}
