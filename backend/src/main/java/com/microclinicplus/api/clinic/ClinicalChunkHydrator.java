package com.microclinicplus.api.clinic;

import static dev.langchain4j.data.document.splitter.DocumentSplitters.recursive;

import java.util.List;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.segment.TextSegment;

final class ClinicalChunkHydrator {

    private ClinicalChunkHydrator() {
    }

    static List<String> split(RagIndexRequest request) {
        return recursive(1000, 150).split(Document.from(request.clinicalText())).stream()
                .map(TextSegment::text)
                .toList();
    }
}