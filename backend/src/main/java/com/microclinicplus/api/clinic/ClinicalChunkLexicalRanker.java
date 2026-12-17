package com.microclinicplus.api.clinic;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

@Service
public class ClinicalChunkLexicalRanker {

    private static final int MAX_RESULTS = 30;
    private static final Pattern TOKEN_PATTERN = Pattern.compile("[\\p{L}\\p{N}]+(?:[./][\\p{L}\\p{N}]+)*");

    public List<RrfRankerService.CandidateChunk> rank(String question, List<RagIndexRequest> records) {
        List<String> questionTokens = tokens(question);
        if (questionTokens.isEmpty()) {
            return List.of();
        }

        Set<String> distinctQuestionTokens = new LinkedHashSet<>(questionTokens);
        Map<RrfRankerService.CandidateChunk, Integer> scores = new HashMap<>();
        for (RagIndexRequest record : records) {
            List<String> chunks = ClinicalChunkHydrator.split(record);
            for (int chunkIndex = 0; chunkIndex < chunks.size(); chunkIndex++) {
                List<String> chunkTokens = tokens(chunks.get(chunkIndex));
                int score = score(questionTokens, distinctQuestionTokens, chunkTokens);
                if (score > 0) {
                    scores.put(new RrfRankerService.CandidateChunk(record.prontuarioId(), chunkIndex), score);
                }
            }
        }

        return scores.entrySet().stream()
                .sorted(Map.Entry.<RrfRankerService.CandidateChunk, Integer>comparingByValue().reversed()
                        .thenComparing(entry -> entry.getKey().prontuarioId())
                        .thenComparing(entry -> entry.getKey().chunkIndex()))
                .limit(MAX_RESULTS)
                .map(Map.Entry::getKey)
                .toList();
    }

    private static int score(
            List<String> questionTokens, Set<String> distinctQuestionTokens, List<String> chunkTokens) {
        Set<String> chunkTokenSet = new HashSet<>(chunkTokens);
        int score = 0;
        for (String token : distinctQuestionTokens) {
            if (chunkTokenSet.contains(token)) {
                score += token.chars().anyMatch(Character::isDigit) ? 4 : 2;
            }
        }
        if (containsSequence(chunkTokens, questionTokens)) {
            score += questionTokens.size() * 2;
        }
        return score;
    }

    private static boolean containsSequence(List<String> text, List<String> phrase) {
        if (phrase.size() > text.size()) {
            return false;
        }
        for (int start = 0; start <= text.size() - phrase.size(); start++) {
            if (text.subList(start, start + phrase.size()).equals(phrase)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> tokens(String text) {
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT);
        Matcher matcher = TOKEN_PATTERN.matcher(normalized);
        List<String> extracted = new ArrayList<>();
        while (matcher.find()) {
            extracted.add(matcher.group());
        }

        List<String> normalizedTokens = new ArrayList<>();
        for (int index = 0; index < extracted.size(); index++) {
            if (extracted.get(index).equals("cid") && index + 1 < extracted.size()
                    && extracted.get(index + 1).equals("10")) {
                normalizedTokens.add("cid10");
                index++;
            } else {
                normalizedTokens.add(extracted.get(index));
            }
        }
        return normalizedTokens;
    }
}