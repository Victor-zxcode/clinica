package com.clinica.rag;

import static com.clinica.rag.RagContracts.CandidateResponse;
import static com.clinica.rag.RagContracts.IndexRequest;
import static com.clinica.rag.RagContracts.SearchRequest;
import static com.clinica.rag.RagContracts.SynthesisRequest;
import static com.clinica.rag.RagContracts.SynthesisResponse;

import io.smallrye.mutiny.Multi;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.inject.Inject;
import org.jboss.resteasy.reactive.RestStreamElementType;

@Path("/internal/v1")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class HistoricoPacienteResource {

    private final HistoricoPacienteAssistant assistant;
    private final HistoricoPacienteIndexer indexer;

    @Inject
    public HistoricoPacienteResource(HistoricoPacienteAssistant assistant, HistoricoPacienteIndexer indexer) {
        this.assistant = assistant;
        this.indexer = indexer;
    }

    @POST
    @Path("/pacientes/{pacienteId}/ia-candidates")
    public CandidateResponse retrieveCandidates(
            @PathParam("pacienteId") @Positive long pacienteId,
            @Valid SearchRequest request) {
        return assistant.retrieveCandidates(request.pergunta(), request.prontuarioIds());
    }

    @POST
    @Path("/ia-synthesis")
    public SynthesisResponse synthesize(@Valid SynthesisRequest request) {
        return assistant.synthesize(request);
    }

    @POST
    @Path("/ia-synthesis/stream")
    @Produces(MediaType.SERVER_SENT_EVENTS)
    @RestStreamElementType(MediaType.TEXT_PLAIN)
    public Multi<String> synthesizeStream(@Valid SynthesisRequest request) {
        return assistant.synthesizeStream(request);
    }

    @POST
    @Path("/prontuarios/embeddings")
    public Response indexar(@Valid IndexRequest request) {
        indexer.indexar(request);
        return Response.noContent().build();
    }
}