// 테스트용 react-i18next 대역. 번역 파일을 네트워크로 받지 않고 키를 그대로 돌려준다.
// 보간 값이 있으면 "키:값" 꼴로 붙여 화면에 값이 들어갔는지 볼 수 있게 한다.
import { vi } from "vitest";

export const i18nMock = () => ({
  useTranslation: () => ({
    t: (key, opts) =>
      opts && typeof opts === "object" && Object.keys(opts).length
        ? `${key}:${Object.values(opts).join(",")}`
        : key,
    i18n: { language: "ko", changeLanguage: vi.fn() },
  }),
  initReactI18next: { type: "3rdParty", init: () => {} },
  I18nextProvider: ({ children }) => children,
});
