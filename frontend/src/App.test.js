import React from "react";
import { describe, test, expect, vi, beforeEach } from "vitest";
import { render, screen } from "@testing-library/react";
import { HelmetProvider } from "react-helmet-async";
import App from "./App.jsx";
import { AuthContext } from "./components/AuthProvider";

// vi.mock 은 import 보다 먼저 올라가므로 대역은 팩토리 안에서 불러온다
vi.mock("react-i18next", async () => (await import("./test-utils/i18nMock")).i18nMock());

const renderApp = (path, user = null) => {
  window.history.pushState({}, "", path);
  return render(
    <HelmetProvider>
      <AuthContext.Provider
        value={{ user, authMessage: null, setAuthMessage: () => {}, logout: () => {} }}
      >
        <App />
      </AuthContext.Provider>
    </HelmetProvider>
  );
};

describe("App 라우팅", () => {
  beforeEach(() => localStorage.clear());

  test("/login 은 로그인 화면을 보인다", () => {
    renderApp("/login");
    expect(screen.getByText("loginToYourAccount")).toBeInTheDocument();
  });

  test("비로그인으로 /documents 에 오면 로그인 화면으로 보낸다", () => {
    renderApp("/documents");
    expect(window.location.pathname).toBe("/login");
    expect(screen.getByText("loginToYourAccount")).toBeInTheDocument();
  });
});
