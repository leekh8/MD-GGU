import { describe, test, expect } from "vitest";
import { isAuthEndpoint } from "./api";

describe("isAuthEndpoint", () => {
  test("로그인, 가입, 갱신, 로그아웃은 토큰 주입과 401 재시도 대상이 아니다", () => {
    for (const url of [
      "/api/v1/auth/login",
      "/api/v1/auth/register",
      "/api/v1/auth/refresh",
      "/api/v1/auth/logout",
    ]) {
      expect(isAuthEndpoint(url)).toBe(true);
    }
  });

  test("문서와 내 정보 요청은 대상이다", () => {
    expect(isAuthEndpoint("/api/v1/documents")).toBe(false);
    expect(isAuthEndpoint("/api/v1/auth/me")).toBe(false);
    expect(isAuthEndpoint(undefined)).toBe(false);
    // 질의 문자열에 인증 경로가 들어 있어도 일반 요청이다
    expect(isAuthEndpoint("/api/v1/documents?next=/api/v1/auth/login")).toBe(false);
    expect(isAuthEndpoint("https://api.example.com/api/v1/auth/refresh")).toBe(true);
  });
});
