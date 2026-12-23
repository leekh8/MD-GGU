// 프론트엔드와 백엔드 간의 통신 담당
import axios from "axios";
import { jwtDecode } from "jwt-decode";

const BACKEND_URL = import.meta.env.VITE_BACKEND_URL;

const apiClient = axios.create({
  baseURL: BACKEND_URL,
  withCredentials: true, // HttpOnly 쿠키(refreshToken) 전송을 위해 필요
  headers: {
    "Cache-Control": "no-cache, no-store, must-revalidate",
  },
});

// 엔드포인트 상수
const ENDPOINTS = {
  REGISTER:      "/api/v1/auth/register",
  LOGIN:         "/api/v1/auth/login",
  LOGOUT:        "/api/v1/auth/logout",
  ME:            "/api/v1/auth/me",
  DOCUMENTS:     "/api/v1/documents",
  DOCUMENT_BY_ID:"/api/v1/documents/",
  STATUS:        "/status",
  REFRESH:       "/api/v1/auth/refresh",
};

// ── 토큰 갱신 상태 관리 (동시 요청 처리) ────────────────────────────────────
let isRefreshing = false;
let pendingQueue = []; // { resolve, reject }[]

const drainQueue = (error, token) => {
  pendingQueue.forEach(({ resolve, reject }) =>
    error ? reject(error) : resolve(token)
  );
  pendingQueue = [];
};

// 동시 요청이 몰려도 refresh는 딱 1회만 수행 — 진행 중이면 큐에서 대기했다가 새 토큰을 공유받는다.
// (요청 인터셉터의 선제 갱신과 응답 인터셉터의 401 재시도가 같은 게이트를 쓰게 해 중복 refresh를 막는다)
const getFreshToken = () => {
  if (isRefreshing) {
    return new Promise((resolve, reject) => pendingQueue.push({ resolve, reject }));
  }
  isRefreshing = true;
  return refreshAccessToken()
    .then((token) => { drainQueue(null, token); return token; })
    .catch((err) => { drainQueue(err, null); forceLogout(); throw err; })
    .finally(() => { isRefreshing = false; });
};

// 로그인, 가입, 갱신, 로그아웃은 Access 토큰을 붙이지도, 401 에 갱신을 시도하지도 않는다.
// 🛑 전에는 갱신 요청(/refresh)도 이 인터셉터를 지나면서 만료된 토큰을 보고 자기 자신이
//    끝나기를 큐에서 기다렸다. 갱신 요청이 아예 나가지 않아 화면이 멈췄다.
//    로그인 실패(401)에도 갱신과 재전송을 해서 한 번 틀린 것이 두 번으로 세어졌다.
const AUTH_ENDPOINTS = [ENDPOINTS.LOGIN, ENDPOINTS.REGISTER, ENDPOINTS.REFRESH, ENDPOINTS.LOGOUT];
// 질의 문자열 안에 경로가 들어 있어도 속지 않게 경로 부분만, 끝이 같은지로 본다
export const isAuthEndpoint = (url = "") => {
  const path = String(url || "").split(/[?#]/)[0].replace(/\/+$/, "");
  return AUTH_ENDPOINTS.some((p) => path === p || path.endsWith(p));
};

// ── 요청 인터셉터: 토큰 주입 ─────────────────────────────────────────────────
apiClient.interceptors.request.use(
  async (config) => {
    if (isAuthEndpoint(config.url)) return config;
    const accessToken = localStorage.getItem("accessToken");
    if (!accessToken) return config;

    try {
      const decoded = jwtDecode(accessToken);
      if (decoded.exp < Date.now() / 1000) {
        // 만료 → 갱신 시도 (동시 요청은 getFreshToken 게이트로 1회만 refresh)
        const newToken = await getFreshToken();
        config.headers.Authorization = `Bearer ${newToken}`;
      } else {
        // 유효 → 그대로 사용
        config.headers.Authorization = `Bearer ${accessToken}`;
      }
    } catch {
      config.headers.Authorization = `Bearer ${accessToken}`;
    }

    return config;
  },
  (error) => Promise.reject(error)
);

// ── 응답 인터셉터: 401 → 토큰 갱신 재시도 / 실패 시 로그아웃 ────────────────
apiClient.interceptors.response.use(
  (response) => response,
  async (error) => {
    const original = error.config;

    // refresh 자체의 401 은 재시도 없이 바로 로그아웃
    if (error.response?.status === 401 && original?.url?.includes(ENDPOINTS.REFRESH)) {
      forceLogout();
      return Promise.reject(error);
    }
    // 로그인, 가입, 로그아웃의 401 은 그대로 돌려준다(비밀번호가 틀린 것이다)
    if (isAuthEndpoint(original?.url)) {
      return Promise.reject(error);
    }

    // 그 외 401 → 1회 갱신 시도 (getFreshToken이 중복 refresh·큐 대기·실패 시 로그아웃까지 처리)
    if (error.response?.status === 401 && !original._retry) {
      original._retry = true;
      try {
        const newToken = await getFreshToken();
        original.headers.Authorization = `Bearer ${newToken}`;
        return apiClient(original);
      } catch (refreshErr) {
        return Promise.reject(refreshErr);
      }
    }

    return Promise.reject(error);
  }
);

// 세션 만료 처리: 스토리지 클리어 후 로그인 페이지로
function forceLogout() {
  localStorage.removeItem("accessToken");
  localStorage.removeItem("csrfToken");
  // React Router 밖에서 실행될 수 있으므로 location.href 사용
  if (!window.location.pathname.startsWith("/login")) {
    window.location.href = "/login";
  }
}

// ── Access Token 갱신 ────────────────────────────────────────────────────────
const refreshAccessToken = async () => {
  const response = await apiClient.post(ENDPOINTS.REFRESH);
  const { accessToken, csrfToken } = response.data.data;
  localStorage.setItem("accessToken", accessToken);
  if (csrfToken) localStorage.setItem("csrfToken", csrfToken);
  return accessToken;
};

// ── 쿠키 헬퍼 ───────────────────────────────────────────────────────────────
export function getCookie(name) {
  const value = `; ${document.cookie}`;
  const parts = value.split(`; ${name}=`);
  if (parts.length === 2) return parts.pop().split(";").shift();
}

// ── 인증 ─────────────────────────────────────────────────────────────────────
export function register(email, password) {
  return apiClient
    .post(ENDPOINTS.REGISTER, { email, password })
    .then((res) => res.data)
    .catch((err) => { throw err.response?.data || err; });
}

export function login(email, password) {
  return apiClient
    .post(ENDPOINTS.LOGIN, { email, password })
    .then((res) => {
      // Refresh 토큰은 HttpOnly 쿠키로만 온다. 본문에는 Access 토큰만 있다
      return { accessToken: res.data.data.accessToken };
    })
    .catch((err) => { throw err.response?.data || err; });
}

export function logout() {
  return apiClient
    .post(ENDPOINTS.LOGOUT)
    .then((res) => res.data)
    .catch((err) => { throw err.response?.data || err; });
}

export function getUser() {
  const accessToken = localStorage.getItem("accessToken");
  if (!accessToken) return Promise.resolve(null);
  return apiClient
    .get(ENDPOINTS.ME)
    .then((res) => res.data.data)
    .catch((err) => { throw err.response?.data || err; });
}

// 바꿀 칸만 보낸다: { username?, newPassword?, currentPassword? }
export const apiUpdateUser = async (changes) => {
  try {
    const response = await apiClient.put(ENDPOINTS.ME, changes);
    return response.data.data;
  } catch (err) {
    // 서버가 준 { success, message } 를 그대로 올려 화면이 이유를 보여 주게 한다
    throw err.response?.data || err;
  }
};

export function apiRefreshToken() {
  return apiClient.post(ENDPOINTS.REFRESH);
}

// ── 문서 ─────────────────────────────────────────────────────────────────────
export function getAllDocuments() {
  return apiClient.get(ENDPOINTS.DOCUMENTS).then((res) => res.data.data || res.data);
}

export function getDocumentById(id) {
  return apiClient.get(`${ENDPOINTS.DOCUMENT_BY_ID}${id}`).then((res) => res.data);
}

export function createDocument(document) {
  return apiClient.post(ENDPOINTS.DOCUMENTS, document).then((res) => res.data);
}

export function updateDocument(id, document) {
  return apiClient.put(`${ENDPOINTS.DOCUMENT_BY_ID}${id}`, document).then((res) => res.data);
}

export function deleteDocument(id) {
  return apiClient.delete(`${ENDPOINTS.DOCUMENT_BY_ID}${id}`).then((res) => res.data);
}

export function getServerStatus() {
  return apiClient.get(ENDPOINTS.STATUS).then((res) => res.data);
}

// ── 마크다운 최적화 ──────────────────────────────────────────────────────────
export function optimizeMarkdown(content) {
  return apiClient
    .post("/api/v1/optimize", { content })
    .then((res) => res.data.data);
}

export function optimizeAndSaveDocument(documentId) {
  return apiClient
    .post(`/api/v1/optimize/${documentId}`)
    .then((res) => res.data.data);
}
