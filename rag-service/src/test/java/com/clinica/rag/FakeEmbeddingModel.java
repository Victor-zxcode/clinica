package com.clinica.rag;

import java.util.List;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;

@Alternative
@Priority(1)
@ApplicationScoped
public class FakeEmbeddingModel implements EmbeddingModel {

    @Override
    public Response<Embedding> embed(String text) {
        return Response.from(testEmbedding());
    }

    @Override
    public Response<Embedding> embed(TextSegment textSegment) {
        return Response.from(testEmbedding());
    }

    @Override
    public Response<List<Embedding>> embedAll(List<TextSegment> segments) {
        return Response.from(segments.stream().map(ignored -> testEmbedding()).toList());
    }

    private Embedding testEmbedding() {
        float[] vector = new float[768];
        vector[0] = 1.0f;
        return Embedding.from(vector);
    }
}