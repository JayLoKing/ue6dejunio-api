package bo.edu.univalle.sis.ue6dejunio_api.application.assessment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import bo.edu.univalle.sis.ue6dejunio_api.application.services.assessment.ScoreSheetService;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.ValidationException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.assessment.AssessmentEvent;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.assessment.AssessmentScore;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.assessment.ScoreSheet;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.criterion.EvaluationCriterion;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.assessment.IAssessmentEventDomain;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.assessment.IAssessmentScoreDomain;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.criterion.ICriterionDomain;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ScoreSheetServiceTest {

    @Mock private ICriterionDomain criterionDomain;
    @Mock private IAssessmentEventDomain eventDomain;
    @Mock private IAssessmentScoreDomain scoreDomain;
    @InjectMocks private ScoreSheetService service;

    private final UUID classGroup = UUID.randomUUID();

    @Test
    void sheet_putsTogetherTheCriteriaTheirItemsAndEveryScore() {
        UUID activity = UUID.randomUUID();
        UUID direct = UUID.randomUUID();
        UUID item = UUID.randomUUID();
        List<EvaluationCriterion> criteria =
                List.of(
                        new EvaluationCriterion(
                                activity, classGroup, 2, "Knowing", "Expo", "Expo", null),
                        new EvaluationCriterion(
                                direct, classGroup, 2, "Being", "Puntual", null, null));
        List<AssessmentEvent> events =
                List.of(new AssessmentEvent(item, activity, classGroup, 2, "Knowing", "Tema 1"));
        List<AssessmentScore> scores =
                List.of(
                        new AssessmentScore(
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                item,
                                null,
                                new BigDecimal("30"),
                                null,
                                null,
                                null,
                                null),
                        new AssessmentScore(
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                null,
                                direct,
                                new BigDecimal("8"),
                                null,
                                null,
                                null,
                                null));
        // No dimension filter: the sheet shows the four of them at once.
        when(criterionDomain.list(classGroup, 2, null)).thenReturn(criteria);
        when(eventDomain.listByClassGroupAndTrimester(classGroup, 2)).thenReturn(events);
        when(scoreDomain.listByClassGroupAndTrimester(classGroup, 2)).thenReturn(scores);

        ScoreSheet sheet = service.sheet(classGroup, 2);

        assertThat(sheet.classGroupId()).isEqualTo(classGroup);
        assertThat(sheet.trimester()).isEqualTo(2);
        assertThat(sheet.criteria()).isEqualTo(criteria);
        assertThat(sheet.events()).isEqualTo(events);
        assertThat(sheet.scores()).isEqualTo(scores);
    }

    @Test
    void sheet_withNoCriteria_asksForNothingElse() {
        // Items and scores both hang off a criterion, so with none there is nothing to fetch.
        when(criterionDomain.list(classGroup, 1, null)).thenReturn(List.of());

        ScoreSheet sheet = service.sheet(classGroup, 1);

        assertThat(sheet.criteria()).isEmpty();
        assertThat(sheet.events()).isEmpty();
        assertThat(sheet.scores()).isEmpty();
        verify(criterionDomain).list(classGroup, 1, null);
        verifyNoInteractions(eventDomain, scoreDomain);
    }

    @Test
    void sheet_rejectsATrimesterOutsideTheSchoolYear() {
        assertThatThrownBy(() -> service.sheet(classGroup, 4))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> service.sheet(classGroup, 0))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> service.sheet(classGroup, null))
                .isInstanceOf(ValidationException.class);
        verifyNoInteractions(criterionDomain, eventDomain, scoreDomain);
    }
}
