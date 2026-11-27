package bo.edu.univalle.sis.ue6dejunio_api.infrastructure.web.dto;

import bo.edu.univalle.sis.ue6dejunio_api.domain.models.assessment.ScoreSheet;
import java.util.List;
import java.util.UUID;

/**
 * The score sheet of one subject and trimester. Each list carries the same element the per-item
 * endpoint returns ({@code GET /api/criteria}, {@code GET /api/assessment-events}, {@code GET
 * /api/assessment-scores/event|criterion}), mapped by the same code, so a client can switch to the
 * sheet without reshaping anything.
 */
public record ScoreSheetResponse(
        UUID classGroupId,
        int trimester,
        List<CriterionResponse> criteria,
        List<EventResponse> events,
        List<AssessmentScoreResponse> scores) {

    public static ScoreSheetResponse from(ScoreSheet s) {
        return new ScoreSheetResponse(
                s.classGroupId(),
                s.trimester(),
                s.criteria().stream().map(CriterionResponse::from).toList(),
                s.events().stream().map(EventResponse::from).toList(),
                s.scores().stream().map(AssessmentScoreResponse::from).toList());
    }
}
