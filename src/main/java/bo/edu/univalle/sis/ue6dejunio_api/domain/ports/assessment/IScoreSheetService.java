package bo.edu.univalle.sis.ue6dejunio_api.domain.ports.assessment;

import bo.edu.univalle.sis.ue6dejunio_api.domain.models.assessment.ScoreSheet;
import java.util.UUID;

/**
 * The score sheet of one subject and trimester as a single read.
 *
 * <p>A port of its own rather than one more method on {@link IAssessmentScoreService}: that service
 * owns the score writes and their consolidation, while this one only reads, composing criteria,
 * items and scores. Keeping it apart leaves the writer's dependencies untouched.
 */
public interface IScoreSheetService {
    ScoreSheet sheet(UUID classGroupId, Integer trimester);
}
