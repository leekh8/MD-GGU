// 문서 목록의 검색과 정렬. 화면과 떼어 두어 단위 테스트로 본다.

// 수정 시각이 없으면(칸이 생기기 전에 만든 문서) 생성 시각, 그것도 없으면 0
const timeOf = (doc) => {
  const raw = doc?.updatedAt || doc?.createdAt;
  const t = raw ? Date.parse(raw) : NaN;
  return Number.isNaN(t) ? 0 : t;
};

const byId = (a, b) => (Number(a?.id) || 0) - (Number(b?.id) || 0);

/**
 * @param {Array} documents 서버가 준 문서 배열
 * @param {string} query    제목과 본문에서 찾을 글자(대소문자 무시)
 * @param {"newest"|"oldest"|"name"} sort
 */
export function filterAndSortDocuments(documents, query = "", sort = "newest") {
  const list = Array.isArray(documents) ? documents : [];
  const q = (query || "").trim().toLowerCase();
  const filtered = q
    ? list.filter((doc) =>
        `${doc?.title || ""}\n${doc?.content || ""}`.toLowerCase().includes(q)
      )
    : [...list];

  if (sort === "name") {
    return filtered.sort((a, b) => (a?.title || "").localeCompare(b?.title || "") || byId(a, b));
  }
  if (sort === "oldest") {
    return filtered.sort((a, b) => timeOf(a) - timeOf(b) || byId(a, b));
  }
  // newest
  return filtered.sort((a, b) => timeOf(b) - timeOf(a) || byId(b, a));
}
