package com.microclinicplus.api.clinic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class RrfRankerServiceTest {

    private final RrfRankerService ranker = new RrfRankerService();

    @Test
    void combinesDenseAndSparseRanksAndDeduplicatesOverlappingKeys() {
        RrfRankerService.CandidateChunk denseOnly = new RrfRankerService.CandidateChunk(1, 0);
        RrfRankerService.CandidateChunk overlap = new RrfRankerService.CandidateChunk(2, 0);
        RrfRankerService.CandidateChunk sparseOnly = new RrfRankerService.CandidateChunk(3, 0);

        List<RrfRankerService.CandidateChunk> fused = ranker.fuseRrf(
                List.of(denseOnly, overlap), List.of(overlap, sparseOnly), 5);

        assertEquals(List.of(overlap, denseOnly, sparseOnly), fused);
    }

    @Test
    void supportsSparseOnlyCandidatesAndEmptyRankings() {
        RrfRankerService.CandidateChunk first = new RrfRankerService.CandidateChunk(1, 0);
        RrfRankerService.CandidateChunk second = new RrfRankerService.CandidateChunk(2, 0);

        assertEquals(List.of(first, second), ranker.fuseRrf(List.of(), List.of(first, second), 5));
        assertTrue(ranker.fuseRrf(List.of(), List.of(), 5).isEmpty());
    }

    @Test
    void breaksEqualScoresByRecordAndChunkKey() {
        RrfRankerService.CandidateChunk laterKey = new RrfRankerService.CandidateChunk(2, 0);
        RrfRankerService.CandidateChunk earlierKey = new RrfRankerService.CandidateChunk(1, 1);

        assertEquals(List.of(earlierKey, laterKey),
                ranker.fuseRrf(List.of(laterKey), List.of(earlierKey), 5));
    }

    @Test
    void capsFusedResultsAtFiveEvenWhenCallerRequestsMore() {
        List<RrfRankerService.CandidateChunk> denseRank = List.of(
                new RrfRankerService.CandidateChunk(1, 0),
                new RrfRankerService.CandidateChunk(2, 0),
                new RrfRankerService.CandidateChunk(3, 0),
                new RrfRankerService.CandidateChunk(4, 0),
                new RrfRankerService.CandidateChunk(5, 0),
                new RrfRankerService.CandidateChunk(6, 0));

        assertEquals(5, ranker.fuseRrf(denseRank, List.of(), 30).size());
        assertEquals(2, ranker.fuseRrf(denseRank, List.of(), 2).size());
    }
}