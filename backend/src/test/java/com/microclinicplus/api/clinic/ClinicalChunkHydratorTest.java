package com.microclinicplus.api.clinic;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

class ClinicalChunkHydratorTest {

    @Test
    void preservesLongClinicalTextAcrossStableChunkIndexes() {
        RagIndexRequest request = new RagIndexRequest(
                1L,
                2L,
                3L,
                LocalDate.of(2026, 12, 13),
                "Dra. Teste",
                "Acompanhamento",
                "Anamnese autorizada. ".repeat(55) + "HYDRATED_CHUNK_MARKER",
                null,
                "R51",
                "Manter acompanhamento.",
                List.of(),
                List.of(),
                List.of());

        List<String> chunks = ClinicalChunkHydrator.split(request);

        assertTrue(chunks.size() > 1);
        assertTrue(chunks.get(2).contains("HYDRATED_CHUNK_MARKER"), chunks.toString());
    }
}