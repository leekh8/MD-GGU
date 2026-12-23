import React from "react";
import { describe, test, expect, vi } from "vitest";
import { render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { HelmetProvider } from "react-helmet-async";
import { AuthContext } from "./AuthProvider";
import HomePage from "./Home";

// vi.mock 은 import 보다 먼저 올라가므로 대역은 팩토리 안에서 불러온다
vi.mock("react-i18next", async () => (await import("../test-utils/i18nMock")).i18nMock());

const renderWithUser = (user) =>
  render(
    <HelmetProvider>
      <MemoryRouter>
        <AuthContext.Provider value={{ user }}>
          <HomePage />
        </AuthContext.Provider>
      </MemoryRouter>
    </HelmetProvider>
  );

describe("HomePage", () => {
  test("로그인한 사용자 이름으로 인사하고 두 링크를 보인다", () => {
    renderWithUser({ username: "testuser" });

    expect(screen.getByText("welcomeUser:testuser")).toBeInTheDocument();
    expect(screen.getByText("view documents")).toHaveAttribute("href", "/documents");
    expect(screen.getByText("start editing")).toHaveAttribute("href", "/editor");
  });

  test("비로그인이면 기능 안내 문구를 보인다", () => {
    renderWithUser(null);

    expect(
      screen.getByText("Explore our features to optimize your markdown documents!")
    ).toBeInTheDocument();
  });
});
