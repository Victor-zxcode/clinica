package com.microclinicplus.api.clinic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class ClinicalChunkLexicalRankerTest {

    private final ClinicalChunkLexicalRanker ranker = new ClinicalChunkLexicalRanker();

    @Test
    void ranksExactMedicationDosageAndFrequencyAheadOfNearMatches() {
        List<RrfRankerService.CandidateChunk> ranked = ranker.rank("Amoxicilina 500mg 8/8h", List.of(
                request(3, null, "Amoxicilina 500mg 8/8h"),
                request(4, null, "Amoxicilina 500mg 12/12h"),
                request(5, null, "Amoxicilina 250mg 8/8h")));

        assertEquals(new RrfRankerService.CandidateChunk(3, 0), ranked.getFirst());
    }

    @Test
    void matchesCid10CodesWithoutLosingTheirPunctuation() {
        List<RrfRankerService.CandidateChunk> ranked = ranker.rank("CID 10 J44.9", List.of(
                request(10, "J44.9", "Diagnóstico confirmado."),
                request(11, "J44.1", "Diagnóstico confirmado.")));

        assertEquals(new RrfRankerService.CandidateChunk(10, 0), ranked.getFirst());
    }

    @Test
    void usesTheExistingHydrationChunkBoundariesForCandidateIndexes() {
        RagIndexRequest record = request(
                20, null, "Anamnese sem alterações. ".repeat(55) + "Amoxicilina 500mg 8/8h");
        List<String> chunks = ClinicalChunkHydrator.split(record);
        int expectedChunkIndex = IntStream.range(0, chunks.size())
                .filter(index -> chunks.get(index).contains("Amoxicilina 500mg 8/8h"))
                .findFirst()
                .orElseThrow();

        List<RrfRankerService.CandidateChunk> ranked = ranker.rank("Amoxicilina 500mg 8/8h", List.of(record));

        assertTrue(expectedChunkIndex > 0);
        assertEquals(new RrfRankerService.CandidateChunk(20, expectedChunkIndex), ranked.getFirst());
    }

    @Test
    void returnsAtMostThirtyCandidatesWithDeterministicKeyOrdering() {
        List<RagIndexRequest> records = IntStream.rangeClosed(1, 35)
                .mapToObj(index -> request(36 - index, null, "Amoxicilina 500mg 8/8h"))
                .toList();

        List<RrfRankerService.CandidateChunk> ranked = ranker.rank("Amoxicilina 500mg 8/8h", records);

        assertEquals(30, ranked.size());
        assertEquals(new RrfRankerService.CandidateChunk(1, 0), ranked.getFirst());
    }

    private static RagIndexRequest request(long recordId, String cid10, String clinicalText) {
        return new RagIndexRequest(
                recordId,
                7,
                recordId,
                LocalDate.of(2026, 12, 16),
                "Dra. Teste",
                "Acompanhamento",
                "Anamnese clínica.",
                null,
                cid10,
                clinicalText,
                List.of(),
                List.of(),
                List.of());
    }
}