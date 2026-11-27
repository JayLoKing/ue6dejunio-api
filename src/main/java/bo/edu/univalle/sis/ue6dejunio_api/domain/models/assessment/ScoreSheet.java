package bo.edu.univalle.sis.ue6dejunio_api.domain.models.assessment;

import bo.edu.univalle.sis.ue6dejunio_api.domain.models.criterion.EvaluationCriterion;
import java.util.List;
import java.util.UUID;

/**
 * Everything the score sheet of one subject and trimester shows, read at once: its criteria, the
 * activity items of the ones fed by an activity, and every score typed on either target.
 *
 * <p>The three lists are flat on purpose, each in the shape its own per-item read already returns,
 * so the sheet is the sum of those reads and never a second definition of them.
 */
public record ScoreSheet(
        UUID classGroupId,
        int trimester,
        List<EvaluationCriterion> criteria,
        List<AssessmentEvent> events,
        List<AssessmentScore> scores) {

    public ScoreSheet {
        criteria = List.copyOf(criteria);
        events = List.copyOf(events);
        scores = List.copyOf(scores);
    }
}
