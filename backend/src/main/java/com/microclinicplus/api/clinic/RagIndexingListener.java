package com.microclinicplus.api.clinic;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class RagIndexingListener {

    private static final Logger logger = LoggerFactory.getLogger(RagIndexingListener.class);
    private final RagServiceClient ragServiceClient;

    public RagIndexingListener(RagServiceClient ragServiceClient) {
        this.ragServiceClient = ragServiceClient;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void indexAfterCommit(ClinicalRecordIndexRequested event) {
        try {
            ragServiceClient.index(event.request());
        } catch (RuntimeException exception) {
            logger.warn("Não foi possível indexar o prontuário para a consulta {}: {} ({})",
                    event.request().consultaId(), exception.getClass().getSimpleName(), exception.getMessage());
        }
    }
}