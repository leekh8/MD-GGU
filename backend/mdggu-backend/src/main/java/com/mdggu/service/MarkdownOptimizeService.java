package com.mdggu.service;

import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 마크다운 최적화 서비스
 * - 추출적 요약 (TF 기반 문장 점수)
 * - 키워드 기반 이모지 추천
 * - 마크다운 내 URL 참고링크 추출
 */
@Service
public class MarkdownOptimizeService {

    // 🛑 링크 글자와 주소 길이에 상한을 둔다. 전에는 `.*?`, `[^]]+` 처럼 끝이 없어서
    //    "[" 가 수만 개 이어진 입력에서 시작 위치마다 끝까지 훑었다(입력 길이의 제곱).
    //    비로그인으로 부를 수 있는 길이라 CPU 를 묶어 두는 요청이 된다.
    static final int MAX_LINK_TEXT = 500;
    static final int MAX_LINK_URL = 2000;

    // 마크다운 문법 제거 패턴
    private static final Pattern MD_SYNTAX = Pattern.compile(
            "(#{1,6}\\s)|([*_]{1,3})|(`{1,3}[^`]*`{1,3})"
                    + "|(\\[[^\\]\\n]{0," + MAX_LINK_TEXT + "}]\\([^)\\n]{0," + MAX_LINK_URL + "}\\))"
                    + "|(^>\\s)", Pattern.MULTILINE);

    // URL 추출 패턴
    private static final Pattern URL_PATTERN = Pattern.compile(
            "\\[([^\\]\\n]{1," + MAX_LINK_TEXT + "})]\\((https?://[^)\\s]{1," + MAX_LINK_URL + "})\\)");

    // 키워드 → 이모지 매핑
    private static final Map<String, String> EMOJI_MAP = new LinkedHashMap<>() {{
        put("오류|에러|버그|error|bug|exception", "🐛");
        put("보안|인증|암호|security|auth|password", "🔐");
        put("배포|빌드|ci|cd|deploy|build", "🚀");
        put("데이터베이스|db|sql|database", "🗄️");
        put("api|rest|graphql|endpoint", "🔌");
        put("성능|최적화|performance|optimize", "⚡");
        put("테스트|test|검증", "🧪");
        put("문서|docs|readme|document", "📄");
        put("설정|config|환경|environment", "⚙️");
        put("로그|log|모니터링|monitoring", "📊");
        put("파일|file|업로드|upload", "📁");
        put("사용자|user|계정|account", "👤");
        put("마크다운|markdown", "📝");
        put("완료|done|success|성공", "✅");
        put("경고|warning|주의", "⚠️");
    }};

    // 키워드 패턴은 한 번만 컴파일한다(전에는 요청마다 15개를 새로 컴파일했다)
    private static final Map<Pattern, String> EMOJI_PATTERNS = new LinkedHashMap<>();
    static {
        EMOJI_MAP.forEach((regex, emoji) -> EMOJI_PATTERNS.put(Pattern.compile(regex), emoji));
    }

    // ── 공개 API ──────────────────────────────────────────────────────────────

    /**
     * 마크다운 전체 최적화 수행
     * @return map(summary, emojis, refs)
     */
    public Map<String, Object> optimize(String markdownContent) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("summary", summarize(markdownContent, 3));
        result.put("emojis", suggestEmojis(markdownContent));
        result.put("refs", extractRefs(markdownContent));
        return result;
    }

    // ── 요약 (추출적) ──────────────────────────────────────────────────────────

    /**
     * TF 기반 추출적 요약: 핵심 단어 빈도가 높은 문장 상위 N개 반환
     */
    public String summarize(String markdown, int topN) {
        String plain = stripMarkdown(markdown);
        String[] sentences = plain.split("(?<=[.!?。])\\s+");

        if (sentences.length <= topN) {
            return plain.trim();
        }

        // 단어 빈도 계산 (불용어 제외)
        Map<String, Integer> termFreq = computeTermFrequency(plain);

        // 문장 점수 = 포함된 단어 TF 합산
        record SentenceScore(int idx, String sentence, double score) {}
        List<SentenceScore> scored = new ArrayList<>();
        for (int i = 0; i < sentences.length; i++) {
            double score = Arrays.stream(tokenize(sentences[i]))
                    .mapToInt(w -> termFreq.getOrDefault(w, 0))
                    .sum();
            scored.add(new SentenceScore(i, sentences[i], score));
        }

        // 상위 N개를 원문 순서 유지하여 반환
        return scored.stream()
                .sorted(Comparator.comparingDouble(SentenceScore::score).reversed())
                .limit(topN)
                .sorted(Comparator.comparingInt(SentenceScore::idx))
                .map(SentenceScore::sentence)
                .collect(Collectors.joining(" "));
    }

    // ── 이모지 추천 ────────────────────────────────────────────────────────────

    /**
     * 내용 키워드 분석 → 관련 이모지 최대 5개 반환
     */
    public List<String> suggestEmojis(String markdown) {
        String lower = markdown.toLowerCase();
        List<String> result = new ArrayList<>();

        for (Map.Entry<Pattern, String> entry : EMOJI_PATTERNS.entrySet()) {
            if (entry.getKey().matcher(lower).find()) {
                result.add(entry.getValue());
            }
            if (result.size() >= 5) break;
        }

        return result.isEmpty() ? List.of("📝") : result;
    }

    // ── 참고링크 추출 ──────────────────────────────────────────────────────────

    /**
     * 마크다운 링크 문법 [텍스트](URL) 에서 URL 추출 → footnote 형식으로 반환
     */
    public List<String> extractRefs(String markdown) {
        Matcher m = URL_PATTERN.matcher(markdown);
        List<String> refs = new ArrayList<>();
        int idx = 1;
        while (m.find()) {
            refs.add(String.format("[%d] %s - %s", idx++, m.group(1), m.group(2)));
        }
        return refs;
    }

    // ── 내부 유틸 ─────────────────────────────────────────────────────────────

    private String stripMarkdown(String markdown) {
        return MD_SYNTAX.matcher(markdown).replaceAll("").trim();
    }

    private String[] tokenize(String text) {
        return text.toLowerCase()
                .replaceAll("[^a-z0-9가-힣\\s]", "")
                .split("\\s+");
    }

    // 🛑 전에는 "이" 가 두 번 들어 있었다. Set.of 는 중복을 받지 않고 IllegalArgumentException
    //    을 던진다. 그것이 클래스 초기화에서 나서 이 서비스 빈을 만들 수 없었고, 그러면
    //    앱 컨텍스트가 뜨지 않는다. CI 통합 테스트가 처음 컨텍스트를 띄우면서 드러났다.
    private static final Set<String> STOPWORDS = Set.of(
            "the", "a", "an", "is", "are", "was", "were", "and", "or", "but",
            "in", "on", "at", "to", "for", "of", "with", "this", "that",
            "이", "그", "저", "을", "를", "가", "은", "는", "에", "의", "와", "과"
    );

    private Map<String, Integer> computeTermFrequency(String text) {
        Map<String, Integer> freq = new HashMap<>();
        for (String word : tokenize(text)) {
            if (word.length() > 1 && !STOPWORDS.contains(word)) {
                freq.merge(word, 1, Integer::sum);
            }
        }
        return freq;
    }
}
