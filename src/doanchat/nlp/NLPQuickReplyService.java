package doanchat.nlp;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Lightweight pure-Java NLP engine for generating 3 contextual Quick Reply suggestions.
 * Uses Vietnamese text normalization, n-gram tokenization, TF-IDF intent scoring,
 * and regex-based conversational heuristics. Loads dictionary from data/nlp_dictionary.txt.
 */
public class NLPQuickReplyService {

    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9\\s?]");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");
    private static final Pattern TIME_PATTERN = Pattern.compile("\\b([01]?\\d|2[0-3])\\s*[:hg]\\s*([0-5]\\d)?\\b");

    private static final List<String> DEFAULT_REPLIES = List.of(
            "OK, mình đã nhận được tin nhắn nhé!",
            "Được bạn ơi, để mình kiểm tra ngay.",
            "Cảm ơn bạn, mình sẽ phản hồi sớm nhất!"
    );

    private static final class IntentProfile {
        final String name;
        final Map<String, Double> keywordWeights = new LinkedHashMap<>();
        final List<String> replies = new ArrayList<>();

        IntentProfile(String name) {
            this.name = name;
        }
    }

    private final Map<String, IntentProfile> intents = new LinkedHashMap<>();
    private final Map<String, Double> idfScores = new HashMap<>();

    public NLPQuickReplyService() {
        loadDictionary();
        computeIdfTable();
    }

    private void loadDictionary() {
        Path dictPath = resolveDictionaryPath();
        if (dictPath != null && Files.isRegularFile(dictPath)) {
            try {
                parseDictionaryFile(dictPath);
            } catch (IOException ex) {
                loadFallbackDictionary();
            }
        }
        if (intents.isEmpty()) {
            loadFallbackDictionary();
        }
    }

    private Path resolveDictionaryPath() {
        Path relative = Paths.get("data", "nlp_dictionary.txt");
        if (Files.isRegularFile(relative)) {
            return relative;
        }
        Path projectPath = Paths.get("D:", "laptrinhmang", "Doanchat", "data", "nlp_dictionary.txt");
        if (Files.isRegularFile(projectPath)) {
            return projectPath;
        }
        return null;
    }

    private void parseDictionaryFile(Path path) throws IOException {
        IntentProfile current = null;
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String rawLine;
            while ((rawLine = reader.readLine()) != null) {
                String line = rawLine.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                if (line.startsWith("[") && line.endsWith("]")) {
                    String intentName = line.substring(1, line.length() - 1).trim();
                    current = new IntentProfile(intentName);
                    intents.put(intentName, current);
                } else if (current != null && line.startsWith("KEYWORDS:")) {
                    String payload = line.substring("KEYWORDS:".length()).trim();
                    for (String entry : payload.split(",")) {
                        String trimmed = entry.trim();
                        if (trimmed.isEmpty()) {
                            continue;
                        }
                        int colonIdx = trimmed.lastIndexOf(':');
                        String phrase;
                        double weight = 2.0;
                        if (colonIdx > 0) {
                            phrase = normalize(trimmed.substring(0, colonIdx));
                            try {
                                weight = Double.parseDouble(trimmed.substring(colonIdx + 1).trim());
                            } catch (NumberFormatException ignored) {
                                weight = 2.0;
                            }
                        } else {
                            phrase = normalize(trimmed);
                        }
                        if (!phrase.isEmpty()) {
                            current.keywordWeights.put(phrase, weight);
                        }
                    }
                } else if (current != null && line.startsWith("REPLIES:")) {
                    String payload = line.substring("REPLIES:".length()).trim();
                    for (String reply : payload.split("\\|")) {
                        String clean = reply.trim();
                        if (!clean.isEmpty()) {
                            current.replies.add(clean);
                        }
                    }
                }
            }
        }
    }

    private void loadFallbackDictionary() {
        intents.clear();
        addFallbackIntent("GREETING",
                Map.of("xin chao", 3.0, "chao", 2.5, "hello", 3.0, "hi", 2.5, "alo", 2.2),
                List.of("Chào bạn! Mình có thể giúp gì cho bạn?",
                        "Chào bạn nha, hôm nay công việc thế nào?",
                        "Hello! Bạn đang cần trao đổi việc gì đó?"));
        addFallbackIntent("WELLBEING",
                Map.of("khoe khong", 3.5, "on khong", 3.0, "sao roi", 2.8, "an com chua", 3.2, "the nao", 2.6),
                List.of("Mình vẫn khỏe, cảm ơn bạn nhé! Còn bạn thì sao?",
                        "Mình ổn lắm, cảm ơn bạn đã hỏi thăm!",
                        "Hơi bận chút nhưng vẫn ổn nè, bạn sao rồi?"));
        addFallbackIntent("WORK_PROGRESS",
                Map.of("tien do", 3.5, "xong chua", 3.5, "bao cao", 3.2, "deadline", 3.5, "du an", 3.0, "task", 3.0, "gui file", 3.2),
                List.of("Mình đang hoàn thiện phần cuối, sắp xong rồi!",
                        "Xong rồi bạn ơi, để mình gửi ngay cho bạn nhé.",
                        "Để mình kiểm tra lại rồi báo bạn ngay nhé!"));
        addFallbackIntent("YES_NO_CONFIRM",
                Map.of("duoc khong", 3.5, "ok khong", 3.5, "dong y", 3.2, "xac nhan", 3.2, "giup minh", 3.2, "phai khong", 3.0),
                List.of("OK, mình đồng ý nhé!",
                        "Được bạn ơi, để mình làm ngay cho.",
                        "Xin lỗi, hiện tại mình chưa tiện, để lát nữa nhé!"));
        addFallbackIntent("SCHEDULE_LOCATION",
                Map.of("may gio", 3.8, "khi nao", 3.2, "o dau", 3.5, "phong nao", 3.5, "hen", 3.0, "ranh khong", 3.5),
                List.of("Tầm 15 phút nữa mình rảnh nhé!",
                        "OK, hẹn gặp bạn đúng giờ đó nha!",
                        "Bạn chọn địa điểm đi, mình qua liền."));
        addFallbackIntent("THANKS_CLOSING",
                Map.of("cam on", 3.5, "thanks", 3.5, "tam biet", 3.5, "bye", 3.5, "ngu ngon", 3.5),
                List.of("Không có gì đâu bạn ơi!",
                        "Rất vui được hỗ trợ bạn nhé!",
                        "Tạm biệt, hẹn gặp lại bạn sau nha!"));
    }

    private void addFallbackIntent(String name, Map<String, Double> keywords, List<String> replies) {
        IntentProfile profile = new IntentProfile(name);
        profile.keywordWeights.putAll(keywords);
        profile.replies.addAll(replies);
        intents.put(name, profile);
    }

    /**
     * Computes Inverse Document Frequency (IDF) across all loaded intent profiles.
     */
    private void computeIdfTable() {
        idfScores.clear();
        int totalIntents = Math.max(1, intents.size());
        Map<String, Integer> docFreq = new HashMap<>();

        for (IntentProfile profile : intents.values()) {
            Set<String> uniqueTerms = new HashSet<>(profile.keywordWeights.keySet());
            for (String term : uniqueTerms) {
                docFreq.merge(term, 1, Integer::sum);
            }
        }
        for (Map.Entry<String, Integer> entry : docFreq.entrySet()) {
            double idf = Math.log((totalIntents + 1.0) / (entry.getValue() + 1.0)) + 1.0;
            idfScores.put(entry.getKey(), idf);
        }
    }

    /**
     * Normalizes Vietnamese and English text into lowercase ASCII tokens while preserving spaces.
     */
    public String normalize(String input) {
        if (input == null) {
            return "";
        }
        String replaced = input.replace('đ', 'd').replace('Đ', 'D');
        String decomposed = Normalizer.normalize(replaced, Normalizer.Form.NFD);
        String withoutDiacritics = COMBINING_MARKS.matcher(decomposed).replaceAll("");
        String lower = withoutDiacritics.toLowerCase(Locale.ROOT);
        String cleaned = NON_ALNUM.matcher(lower).replaceAll(" ");
        return MULTI_SPACE.matcher(cleaned).replaceAll(" ").trim();
    }

    /**
     * Detects the highest-scoring intent name for a given incoming message.
     */
    public String detectIntent(String message) {
        Map<String, Double> scores = scoreIntents(message);
        String bestIntent = "GENERAL";
        double bestScore = 0.0;
        for (Map.Entry<String, Double> entry : scores.entrySet()) {
            if (entry.getValue() > bestScore) {
                bestScore = entry.getValue();
                bestIntent = entry.getKey();
            }
        }
        return bestScore > 0.35 ? bestIntent : "GENERAL";
    }

    /**
     * Returns exactly 3 contextual quick-reply suggestions for the received message.
     */
    public List<String> suggestReplies(String incomingMessage) {
        if (incomingMessage == null || incomingMessage.isBlank()) {
            return new ArrayList<>(DEFAULT_REPLIES);
        }

        Map<String, Double> scores = scoreIntents(incomingMessage);
        List<Map.Entry<String, Double>> ranked = new ArrayList<>(scores.entrySet());
        ranked.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));

        List<String> suggestions = new ArrayList<>(3);
        if (!ranked.isEmpty() && ranked.get(0).getValue() > 0.35) {
            IntentProfile topProfile = intents.get(ranked.get(0).getKey());
            if (topProfile != null) {
                // If second intent also has a strong score, blend 2 from top + 1 from second
                boolean hasStrongSecondary = ranked.size() > 1
                        && ranked.get(1).getValue() >= ranked.get(0).getValue() * 0.55
                        && ranked.get(1).getValue() > 1.0;

                int takeFromTop = hasStrongSecondary ? 2 : 3;
                for (int i = 0; i < Math.min(takeFromTop, topProfile.replies.size()); i++) {
                    addUnique(suggestions, topProfile.replies.get(i));
                }
                if (hasStrongSecondary) {
                    IntentProfile secondProfile = intents.get(ranked.get(1).getKey());
                    if (secondProfile != null && !secondProfile.replies.isEmpty()) {
                        addUnique(suggestions, secondProfile.replies.get(0));
                    }
                }
            }
        }

        // Fill remaining slots with sensible defaults
        for (String fallback : DEFAULT_REPLIES) {
            if (suggestions.size() >= 3) {
                break;
            }
            addUnique(suggestions, fallback);
        }
        return Collections.unmodifiableList(suggestions.subList(0, Math.min(3, suggestions.size())));
    }

    public List<String> getDefaultReplies() {
        return new ArrayList<>(DEFAULT_REPLIES);
    }

    private void addUnique(List<String> list, String candidate) {
        if (candidate != null && !candidate.isBlank() && !list.contains(candidate)) {
            list.add(candidate);
        }
    }

    private Map<String, Double> scoreIntents(String rawMessage) {
        String normalized = normalize(rawMessage);
        boolean hasQuestionMark = rawMessage.contains("?");
        String withoutQuestionMark = normalized.replace("?", " ").trim();
        withoutQuestionMark = MULTI_SPACE.matcher(withoutQuestionMark).replaceAll(" ");

        List<String> tokens = withoutQuestionMark.isEmpty()
                ? Collections.emptyList()
                : Arrays.asList(withoutQuestionMark.split(" "));

        Map<String, Integer> ngramFreq = buildNgramFrequencies(tokens);
        int totalNgrams = Math.max(1, ngramFreq.values().stream().mapToInt(Integer::intValue).sum());

        Map<String, Double> scores = new LinkedHashMap<>();
        for (IntentProfile profile : intents.values()) {
            double score = 0.0;
            for (Map.Entry<String, Double> kw : profile.keywordWeights.entrySet()) {
                String phrase = kw.getKey();
                double weight = kw.getValue();
                int count = ngramFreq.getOrDefault(phrase, 0);
                if (count > 0) {
                    double tf = (double) count / totalNgrams;
                    double idf = idfScores.getOrDefault(phrase, 1.0);
                    // Combine normalized TF-IDF with phrase length bonus and dictionary weight
                    int wordCount = phrase.split(" ").length;
                    double lengthBoost = 1.0 + (wordCount - 1) * 0.45;
                    score += (tf * 4.0 + 1.0) * idf * weight * lengthBoost;
                }
            }
            scores.put(profile.name, score);
        }

        // Conversational heuristic boosts
        if (TIME_PATTERN.matcher(withoutQuestionMark).find()) {
            scores.merge("SCHEDULE_LOCATION", 4.0, Double::sum);
        }
        if (hasQuestionMark) {
            if (withoutQuestionMark.endsWith("khong") || withoutQuestionMark.endsWith("chu")
                    || withoutQuestionMark.endsWith("duoc") || withoutQuestionMark.endsWith("nhi")) {
                scores.merge("YES_NO_CONFIRM", 1.8, Double::sum);
            }
            if (withoutQuestionMark.contains("chua")) {
                scores.merge("WORK_PROGRESS", 1.2, Double::sum);
            }
        }
        return scores;
    }

    private Map<String, Integer> buildNgramFrequencies(List<String> tokens) {
        Map<String, Integer> freq = new HashMap<>();
        int n = tokens.size();
        for (int i = 0; i < n; i++) {
            freq.merge(tokens.get(i), 1, Integer::sum);
            if (i + 1 < n) {
                String bigram = tokens.get(i) + " " + tokens.get(i + 1);
                freq.merge(bigram, 1, Integer::sum);
            }
            if (i + 2 < n) {
                String trigram = tokens.get(i) + " " + tokens.get(i + 1) + " " + tokens.get(i + 2);
                freq.merge(trigram, 1, Integer::sum);
            }
        }
        return freq;
    }
}

