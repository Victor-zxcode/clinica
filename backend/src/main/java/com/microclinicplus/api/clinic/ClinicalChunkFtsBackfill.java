package com.microclinicplus.api.clinic;

import java.util.List;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.clinic.fts.backfill.enabled", havingValue = "true", matchIfMissing = true)
public class ClinicalChunkFtsBackfill implements ApplicationRunner {

    private static final int BATCH_SIZE = 100;

    private final JdbcTemplate jdbc;
    private final ClinicService clinicService;
    private final ClinicalChunkFtsIndexer indexer;

    public ClinicalChunkFtsBackfill(
            JdbcTemplate jdbc,
            ClinicService clinicService,
            ClinicalChunkFtsIndexer indexer) {
        this.jdbc = jdbc;
        this.clinicService = clinicService;
        this.indexer = indexer;
    }

    @Override
    public void run(ApplicationArguments args) {
        long lastId = 0;
        while (true) {
            List<Long> missingRecordIds = jdbc.query("""
                    SELECT record.id
                    FROM tb_prontuarios record
                    WHERE record.id > ?
                      AND NOT EXISTS (
                          SELECT 1 FROM tb_prontuario_fts_index fts
                          WHERE fts.prontuario_id = record.id
                      )
                    ORDER BY record.id
                    LIMIT ?
                    """, (rs, row) -> rs.getLong(1), lastId, BATCH_SIZE);
            if (missingRecordIds.isEmpty()) {
                return;
            }
            for (Long recordId : missingRecordIds) {
                indexer.index(clinicService.ragIndexRequestForBackfill(recordId));
                lastId = recordId;
            }
        }
    }
}