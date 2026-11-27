package bo.edu.univalle.sis.ue6dejunio_api.application.services.assessment;

import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.ValidationException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.assessment.AssessmentEvent;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.assessment.AssessmentScore;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.assessment.ScoreSheet;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.criterion.EvaluationCriterion;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.assessment.IAssessmentEventDomain;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.assessment.IAssessmentScoreDomain;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.assessment.IScoreSheetService;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.criterion.ICriterionDomain;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads the whole sheet in a constant number of statements: the criteria, every item of them and
 * every score of them, each in one query. The web used to ask for those one criterion and one item
 * at a time, some thirty requests per subject, which a teacher moving between subjects turned into
 * a rate-limit refusal.
 */
@Service
public class ScoreSheetService implements IScoreSheetService {

    private static final int FIRST_TRIMESTER = 1;
    private static final int LAST_TRIMESTER = 3;

    private final ICriterionDomain criterionDomain;
    private final IAssessmentEventDomain eventDomain;
    private final IAssessmentScoreDomain scoreDomain;

    public ScoreSheetService(
            ICriterionDomain criterionDomain,
            IAssessmentEventDomain eventDomain,
            IAssessmentScoreDomain scoreDomain) {
        this.criterionDomain = criterionDomain;
        this.eventDomain = eventDomain;
        this.scoreDomain = scoreDomain;
    }

    /**
     * One transaction for the three reads, so they describe the same moment and share one
     * persistence context. Items and scores both hang off a criterion, so a trimester without
     * criteria answers empty without asking for them.
     */
    @Override
    @Transactional(readOnly = true)
    public ScoreSheet sheet(UUID classGroupId, Integer trimester) {
        if (trimester == null || trimester < FIRST_TRIMESTER || trimester > LAST_TRIMESTER) {
            throw new ValidationException("El trimestre debe estar entre 1 y 3");
        }
        List<EvaluationCriterion> criteria = criterionDomain.list(classGroupId, trimester, null);
        if (criteria.isEmpty()) {
            return new ScoreSheet(classGroupId, trimester, List.of(), List.of(), List.of());
        }
        List<AssessmentEvent> events =
                eventDomain.listByClassGroupAndTrimester(classGroupId, trimester);
        List<AssessmentScore> scores =
                scoreDomain.listByClassGroupAndTrimester(classGroupId, trimester);
        return new ScoreSheet(classGroupId, trimester, criteria, events, scores);
    }
}
