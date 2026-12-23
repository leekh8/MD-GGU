import { describe, test, expect } from "vitest";
import { filterAndSortDocuments } from "./documentList";

const docs = [
  { id: 1, title: "Banana", content: "yellow", updatedAt: "2026-01-02T00:00:00Z" },
  { id: 2, title: "apple", content: "red fruit", updatedAt: "2026-01-03T00:00:00Z" },
  { id: 3, title: "Cherry", content: "Red and small", createdAt: "2026-01-01T00:00:00Z" },
  { id: 4, title: "Old", content: "no timestamps" },
];

const ids = (list) => list.map((d) => d.id);

describe("filterAndSortDocuments", () => {
  test("newest: 수정 시각, 없으면 생성 시각 순. 시각이 없는 옛 문서는 뒤로", () => {
    expect(ids(filterAndSortDocuments(docs, "", "newest"))).toEqual([2, 1, 3, 4]);
  });

  test("oldest 는 newest 의 반대", () => {
    expect(ids(filterAndSortDocuments(docs, "", "oldest"))).toEqual([4, 3, 1, 2]);
  });

  test("name 은 제목 순", () => {
    expect(ids(filterAndSortDocuments(docs, "", "name"))).toEqual([2, 1, 3, 4]);
  });

  test("검색은 제목과 본문에서 대소문자 없이 찾는다", () => {
    expect(ids(filterAndSortDocuments(docs, "  RED ", "newest"))).toEqual([2, 3]);
    expect(ids(filterAndSortDocuments(docs, "banana", "newest"))).toEqual([1]);
    expect(filterAndSortDocuments(docs, "zzz", "newest")).toEqual([]);
  });

  test("원본 배열을 바꾸지 않고, 배열이 아니면 빈 배열", () => {
    const copy = [...docs];
    filterAndSortDocuments(docs, "", "name");
    expect(docs).toEqual(copy);
    expect(filterAndSortDocuments(null)).toEqual([]);
    expect(filterAndSortDocuments(undefined, "x")).toEqual([]);
  });
});
