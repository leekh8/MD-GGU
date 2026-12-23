// 문서 관련 API 엔드포인트
package com.mdggu.controller;

import com.mdggu.controller.dto.DocumentRequest;
import com.mdggu.model.Document;
import com.mdggu.service.DocumentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 남의 문서는 있어도 404 로 답한다. 403 으로 답하면 그 id 가 있다는 것이 드러난다.
 */
@Tag(name = "Documents", description = "마크다운 문서 CRUD")
@RestController
@RequestMapping("/api/v1/documents")
public class DocumentController {

    @Autowired
    private DocumentService documentService;

    @Operation(summary = "내 문서 목록 조회")
    @GetMapping
    public List<Document> getAllDocuments() {
        return documentService.findAllDocumentsByCurrentUser();
    }

    @Operation(summary = "문서 단건 조회", description = "본인 소유 문서만 조회 가능")
    @GetMapping("/{id}")
    public ResponseEntity<Document> getDocumentById(@PathVariable Long id) {
        return documentService.findOwnedDocument(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @Operation(summary = "문서 생성")
    @PostMapping
    public Document createDocument(@Valid @RequestBody DocumentRequest request) {
        return documentService.createDocument(request.title(), request.contentOrEmpty());
    }

    @Operation(summary = "문서 수정", description = "본인 소유 문서만 수정 가능")
    @PutMapping("/{id}")
    public ResponseEntity<Document> updateDocument(@PathVariable Long id, @Valid @RequestBody DocumentRequest request) {
        return documentService.updateOwnedDocument(id, request.title(), request.contentOrEmpty())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @Operation(summary = "문서 삭제", description = "본인 소유 문서만 삭제 가능")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteDocument(@PathVariable Long id) {
        return documentService.deleteOwnedDocument(id)
                ? ResponseEntity.ok().build()
                : ResponseEntity.notFound().build();
    }
}
