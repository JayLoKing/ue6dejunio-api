package bo.edu.univalle.sis.ue6dejunio_api.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import bo.edu.univalle.sis.ue6dejunio_api.domain.models.assessment.AssessmentScore;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.assessment.IAssessmentScoreDomain;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Spec: every score of one subject and trimester in a single read — the ones typed on an activity
 * item and the ones typed straight onto a criterion — which the score sheet needs instead of one
 * request per item and per criterion.
 *
 * <p>Against Postgres because what is under test is the query: a criterion scored directly has no
 * event to walk through, so a join that forgets that branch drops the row silently.
 */
class ScoreSheetScoreQueryIT extends AbstractIntegrationTest {

    @Autowired private IAssessmentScoreDomain scoreDomain;
    @Autowired private EntityManagerFactory entityManagerFactory;

    private UUID teacher;
    private UUID course;
    private UUID classGroup;
    private UUID otherClassGroup;
    private UUID enrollment;

    @BeforeEach
    void seed() {
        teacher = seedUser("Teacher", false);
        course = seedCourse(teacher, "A");
        classGroup = seedClassGroup(course, teacher, "Matematicas");
        otherClassGroup = seedClassGroup(course, teacher, "Lenguaje");
        enrollment = seedEnrollment(seedStudent(), course);
    }

    private UUID scoreIdOf(String targetColumn, UUID targetId) {
        return jdbc.queryForObject(
                "SELECT id_assessment_score FROM assessment_scores WHERE id_course_enrollment = ? "
                        + "AND "
                        + targetColumn
                        + " = ?",
                UUID.class,
                enrollment,
                targetId);
    }

    @Test
    void listsTheScoresOfTheItemsAndOfTheDirectCriteria() {
        UUID activity = seedActivityCriterion(classGroup, 1, "Knowing", "Exposicion", "Exposicion");
        UUID item1 = seedEvent(activity, "Tema 1");
        UUID item2 = seedEvent(activity, "Tema 2");
        UUID direct = seedCriterion(classGroup, 1, "Being", "Puntualidad");
        seedEventScore(enrollment, item1, 30);
        seedEventScore(enrollment, item2, 40);
        seedCriterionScore(enrollment, direct, 8);

        List<AssessmentScore> scores = scoreDomain.listByClassGroupAndTrimester(classGroup, 1);

        assertThat(scores).hasSize(3);
        assertThat(scores)
                .extracting(AssessmentScore::eventId, AssessmentScore::criterionId)
                .containsExactlyInAnyOrder(
                        tuple(item1, null), tuple(item2, null), tuple(null, direct));
        AssessmentScore directScore =
                scores.stream().filter(s -> direct.equals(s.criterionId())).findFirst().get();
        assertThat(directScore.id()).isEqualTo(scoreIdOf("id_criterion", direct));
        assertThat(directScore.courseEnrollmentId()).isEqualTo(enrollment);
        assertThat(directScore.score()).isEqualByComparingTo(new BigDecimal("8"));
    }

    @Test
    void leavesOutScoresOfAnotherTrimesterOrAnotherSubject() {
        UUID ownDirect = seedCriterion(classGroup, 1, "Being", "Puntualidad");
        UUID otherTrimester = seedCriterion(classGroup, 2, "Being", "Puntualidad");
        UUID otherSubject = seedCriterion(otherClassGroup, 1, "Being", "Puntualidad");
        UUID otherTrimesterActivity =
                seedActivityCriterion(classGroup, 2, "Knowing", "Exposicion", "Exposicion");
        UUID otherSubjectActivity =
                seedActivityCriterion(otherClassGroup, 1, "Knowing", "Exposicion", "Exposicion");
        seedCriterionScore(enrollment, ownDirect, 9);
        seedCriterionScore(enrollment, otherTrimester, 7);
        seedCriterionScore(enrollment, otherSubject, 6);
        seedEventScore(enrollment, seedEvent(otherTrimesterActivity, "Tema 1"), 20);
        seedEventScore(enrollment, seedEvent(otherSubjectActivity, "Tema 1"), 21);

        assertThat(scoreDomain.listByClassGroupAndTrimester(classGroup, 1))
                .extracting(AssessmentScore::criterionId)
                .containsExactly(ownDirect);
    }

    @Test
    void namesTheAuthorsOfEachScore() {
        UUID direct = seedCriterion(classGroup, 1, "Being", "Puntualidad");
        seedCriterionScore(enrollment, direct, 8);
        jdbc.update(
                "UPDATE assessment_scores SET created_by = ?, updated_by = ?", teacher, teacher);

        AssessmentScore score = scoreDomain.listByClassGroupAndTrimester(classGroup, 1).getFirst();

        assertThat(score.createdBy().id()).isEqualTo(teacher);
        assertThat(score.createdBy().fullName()).startsWith("Nombre");
        assertThat(score.updatedBy().id()).isEqualTo(teacher);
    }

    @Test
    void anEmptyTrimester_isAnEmptyList() {
        assertThat(scoreDomain.listByClassGroupAndTrimester(classGroup, 3)).isEmpty();
    }

    @Test
    void costsThreeStatements_howeverManyScores() {
        // One for the scores with their targets, one for the names of every author in them, and one
        // for the EAGER role of those users: per distinct role, never per row, so a whole roster
        // typed by one teacher costs the same three as a single score.
        for (int c = 0; c < 4; c++) {
            UUID activity =
                    seedActivityCriterion(classGroup, 1, "Knowing", "Criterio " + c, "Act " + c);
            UUID direct = seedCriterion(classGroup, 1, "Doing", "Directo " + c);
            for (int s = 0; s < 5; s++) {
                UUID student = seedEnrollment(seedStudent(), course);
                seedEventScore(student, seedEvent(activity, "Tema " + s), 30);
                seedCriterionScore(student, direct, 20);
            }
        }
        jdbc.update(
                "UPDATE assessment_scores SET created_by = ?, updated_by = ?", teacher, teacher);
        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        List<AssessmentScore> scores = scoreDomain.listByClassGroupAndTrimester(classGroup, 1);

        assertThat(scores).hasSize(40);
        assertThat(stats.getPrepareStatementCount()).isEqualTo(3);
    }
}
