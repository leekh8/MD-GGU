// Document 엔티티에 대한 데이터 액세스
package com.mdggu.repository;

import com.mdggu.model.Document;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DocumentRepository extends JpaRepository<Document, Long> {
    List<Document> findAllByUsername(String username);

    /** 소유자 조건을 쿼리에 넣는다. 남의 문서는 "없는 문서" 와 같게 보인다 */
    Optional<Document> findByIdAndUsername(Long id, String username);

    void deleteAllByUsername(String username);
}
