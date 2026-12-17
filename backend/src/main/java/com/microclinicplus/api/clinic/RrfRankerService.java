package com.microclinicplus.api.clinic;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;

@Service
public class RrfRankerService {

    private static final int K_CONSTANT = 60;
    private static final int MAX_RESULTS = 5;

    public List<CandidateChunk> fuseRrf(
            List<CandidateChunk> denseRank, List<CandidateChunk> sparseRank, int topN) {
        int resultLimit = Math.min(Math.max(topN, 0), MAX_RESULTS);
        if (resultLimit == 0) {
            return List.of();
        }

        Map<CandidateChunk, Double> scores = new HashMap<>();
        addRankScores(denseRank, scores);
        addRankScores(sparseRank, scores);
        return scores.entrySet().stream()
                .sorted(Map.Entry.<CandidateChunk, Double>comparingByValue().reversed()
                        .thenComparing(entry -> entry.getKey().prontuarioId())
                        .thenComparing(entry -> entry.getKey().chunkIndex()))
                .limit(resultLimit)
                .map(Map.Entry::getKey)
                .toList();
    }

    private static void addRankScores(List<CandidateChunk> ranking, Map<CandidateChunk, Double> scores) {
        Set<CandidateChunk> seen = new HashSet<>();
        for (int index = 0; index < ranking.size(); index++) {
            CandidateChunk candidate = ranking.get(index);
            if (candidate != null && seen.add(candidate)) {
                scores.merge(candidate, 1.0 / (K_CONSTANT + index + 1), Double::sum);
            }
        }
    }

    public record CandidateChunk(long prontuarioId, int chunkIndex) {
    }
}