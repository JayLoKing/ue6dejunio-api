package bo.edu.univalle.sis.ue6dejunio_api.integration;

import static org.assertj.core.api.Assertions.assertThat;

import bo.edu.univalle.sis.ue6dejunio_api.domain.models.assessment.AssessmentEvent;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.assessment.IAssessmentEventDomain;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Spec: every activity item of one subject and trimester in a single read, which the score sheet
 * needs instead of one request per criterion.
 *
 * <p>Driven against Postgres and not a mocked port because the point is the query: which rows it
 * keeps and how many statements it costs once the EAGER criterion and class group come along.
 */
class ScoreSheetEventQueryIT extends AbstractIntegrationTest {

    @Autowired private IAssessmentEventDomain eventDomain;
    @Autowired private EntityManagerFactory entityManagerFactory;

    private UUID classGroup;
    private UUID otherClassGroup;

    @BeforeEach
    void seed() {
        UUID teacher = seedUser("Teacher", false);
        UUID course = seedCourse(teacher, "A");
        classGroup = seedClassGroup(course, teacher, "Matematicas");
        otherClassGroup = seedClassGroup(course, teacher, "Lenguaje");
    }

    private UUID seedEventAt(UUID criterionId, String title, String createdAt) {
        UUID id = seedEvent(criterionId, title);
        jdbc.update(
                "UPDATE assessment_events SET created_at = CAST(? AS timestamp) "
                        + "WHERE id_assessment_event = ?",
                createdAt,
                id);
        return id;
    }

    @Test
    void listsTheItemsOfEveryCriterionOfTheSubjectAndTrimester_inCreationOrder() {
        UUID knowing = seedActivityCriterion(classGroup, 1, "Knowing", "Exposicion", "Exposicion");
        UUID doing = seedActivityCriterion(classGroup, 1, "Doing", "Practica", "Practica");
        UUID second = seedEventAt(knowing, "Tema 2", "2026-03-02 08:00:00");
        UUID first = seedEventAt(knowing, "Tema 1", "2026-03-01 08:00:00");
        UUID doingItem = seedEventAt(doing, "Lab 1", "2026-03-01 09:00:00");

        List<AssessmentEvent> events = eventDomain.listByClassGroupAndTrimester(classGroup, 1);

        assertThat(events).extracting(AssessmentEvent::id).contains(first, second, doingItem);
        assertThat(events).hasSize(3);
        List<UUID> knowingItems =
                events.stream()
                        .filter(e -> e.criterionId().equals(knowing))
                        .map(AssessmentEvent::id)
                        .toList();
        assertThat(knowingItems).containsExactly(first, second);
        AssessmentEvent mapped =
                events.stream().filter(e -> e.id().equals(first)).findFirst().orElseThrow();
        assertThat(mapped.classGroupId()).isEqualTo(classGroup);
        assertThat(mapped.trimester()).isEqualTo(1);
        assertThat(mapped.dimension()).isEqualTo("Knowing");
        assertThat(mapped.title()).isEqualTo("Tema 1");
    }

    @Test
    void leavesOutItemsOfAnotherTrimesterOrAnotherSubject() {
        UUID own = seedActivityCriterion(classGroup, 1, "Knowing", "Exposicion", "Exposicion");
        UUID otherTrimester =
                seedActivityCriterion(classGroup, 2, "Knowing", "Exposicion", "Exposicion");
        UUID otherSubject =
                seedActivityCriterion(otherClassGroup, 1, "Knowing", "Exposicion", "Exposicion");
        UUID kept = seedEvent(own, "Tema 1");
        seedEvent(otherTrimester, "Tema 1");
        seedEvent(otherSubject, "Tema 1");

        assertThat(eventDomain.listByClassGroupAndTrimester(classGroup, 1))
                .extracting(AssessmentEvent::id)
                .containsExactly(kept);
    }

    @Test
    void anEmptyTrimester_isAnEmptyList() {
        assertThat(eventDomain.listByClassGroupAndTrimester(classGroup, 3)).isEmpty();
    }

    @Test
    void costsOneStatement_howeverManyCriteriaAndItems() {
        for (int c = 0; c < 6; c++) {
            UUID criterion =
                    seedActivityCriterion(classGroup, 1, "Knowing", "Criterio " + c, "Act " + c);
            for (int i = 0; i < 4; i++) {
                seedEvent(criterion, "Tema " + i);
            }
        }
        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        List<AssessmentEvent> events = eventDomain.listByClassGroupAndTrimester(classGroup, 1);

        assertThat(events).hasSize(24);
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
    }
}
