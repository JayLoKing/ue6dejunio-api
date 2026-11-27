package bo.edu.univalle.sis.ue6dejunio_api.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.assessment.IScoreSheetService;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.EntityManagerFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Spec: {@code GET /api/assessment-scores/sheet} answers the whole score sheet of one subject and
 * trimester in one request, where the web used to spend one per criterion and per item and ran into
 * the rate limit when a teacher moved between subjects.
 *
 * <p>Who may read it is exactly who may list the subject's criteria: the guard is the same {@code
 * canReadClassGroup}, so the homeroom teacher of the course and the teacher of the subject read it,
 * anybody else does not, and a teacher's reach ends with the active gestión.
 */
class ScoreSheetEndpointIT extends AbstractIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private IScoreSheetService sheetService;
    @Autowired private EntityManagerFactory entityManagerFactory;

    private UUID homeroomTeacher;
    private UUID subjectTeacher;
    private UUID strangerTeacher;
    private UUID director;
    private UUID course;
    private UUID classGroup;
    private UUID enrollment;

    @BeforeEach
    void seed() {
        homeroomTeacher = seedUser("Teacher", false);
        subjectTeacher = seedUser("Teacher", true);
        strangerTeacher = seedUser("Teacher", false);
        director = seedUser("Director", false);
        course = seedCourse(homeroomTeacher, "A");
        classGroup = seedClassGroup(course, subjectTeacher, "Matematicas");
        enrollment = seedEnrollment(seedStudent(), course);
    }

    private ResultActions sheet(UUID classGroupId, String trimester, UUID caller, String role)
            throws Exception {
        return mvc.perform(
                get("/api/assessment-scores/sheet")
                        .param("id_class_group", classGroupId.toString())
                        .param("trimester", trimester)
                        .header("Authorization", "Bearer " + tokenFor(caller, role)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static List<String> values(JsonNode array, String field) {
        List<String> out = new ArrayList<>();
        array.forEach(n -> out.add(n.get(field).isNull() ? null : n.get(field).asText()));
        return out;
    }

    @Test
    void returnsTheCriteriaTheirItemsAndEveryScoreOfTheTrimester() throws Exception {
        UUID activity = seedActivityCriterion(classGroup, 1, "Knowing", "Exposicion", "Exposicion");
        UUID item1 = seedEvent(activity, "Tema 1");
        UUID item2 = seedEvent(activity, "Tema 2");
        UUID direct = seedCriterion(classGroup, 1, "Being", "Puntualidad");
        seedEventScore(enrollment, item1, 30);
        seedEventScore(enrollment, item2, 40);
        seedCriterionScore(enrollment, direct, 8);

        JsonNode sheet =
                body(sheet(classGroup, "1", subjectTeacher, "Teacher").andExpect(status().isOk()));

        assertThat(sheet.get("classGroupId").asText()).isEqualTo(classGroup.toString());
        assertThat(sheet.get("trimester").asInt()).isEqualTo(1);
        assertThat(values(sheet.get("criteria"), "id"))
                .containsExactlyInAnyOrder(activity.toString(), direct.toString());
        assertThat(values(sheet.get("events"), "id"))
                .containsExactlyInAnyOrder(item1.toString(), item2.toString());
        assertThat(values(sheet.get("events"), "criterionId")).containsOnly(activity.toString());
        JsonNode scores = sheet.get("scores");
        assertThat(scores).hasSize(3);
        assertThat(values(scores, "eventId"))
                .containsExactlyInAnyOrder(item1.toString(), item2.toString(), null);
        assertThat(values(scores, "criterionId"))
                .containsExactlyInAnyOrder(null, null, direct.toString());
        assertThat(values(scores, "courseEnrollmentId")).containsOnly(enrollment.toString());
        JsonNode directScore = null;
        for (JsonNode s : scores) {
            if (direct.toString().equals(s.get("criterionId").asText())) {
                directScore = s;
            }
        }
        assertThat(directScore).isNotNull();
        assertThat(directScore.get("score").decimalValue()).isEqualByComparingTo("8");
        // Same shapes as the per-item reads the sheet replaces.
        assertThat(directScore.has("recordedAt")).isTrue();
        assertThat(directScore.has("createdBy")).isTrue();
        assertThat(sheet.get("criteria").get(0).has("activityName")).isTrue();
        assertThat(sheet.get("events").get(0).has("title")).isTrue();
    }

    @Test
    void leavesOutScoresOfAnotherTrimesterOrAnotherSubject() throws Exception {
        UUID own = seedCriterion(classGroup, 1, "Being", "Puntualidad");
        UUID otherTrimester = seedCriterion(classGroup, 2, "Being", "Puntualidad");
        UUID otherSubject =
                seedCriterion(
                        seedClassGroup(course, subjectTeacher, "Lenguaje"),
                        1,
                        "Being",
                        "Puntualidad");
        seedCriterionScore(enrollment, own, 9);
        seedCriterionScore(enrollment, otherTrimester, 7);
        seedCriterionScore(enrollment, otherSubject, 6);

        JsonNode sheet =
                body(sheet(classGroup, "1", subjectTeacher, "Teacher").andExpect(status().isOk()));

        assertThat(values(sheet.get("criteria"), "id")).containsExactly(own.toString());
        assertThat(values(sheet.get("scores"), "criterionId")).containsExactly(own.toString());
        assertThat(sheet.get("events")).isEmpty();
    }

    @Test
    void anEmptyTrimester_isOkWithEmptyLists() throws Exception {
        JsonNode sheet =
                body(sheet(classGroup, "3", subjectTeacher, "Teacher").andExpect(status().isOk()));

        assertThat(sheet.get("criteria")).isEmpty();
        assertThat(sheet.get("events")).isEmpty();
        assertThat(sheet.get("scores")).isEmpty();
    }

    @Test
    void homeroomTeacherOfTheCourse_readsIt() throws Exception {
        sheet(classGroup, "1", homeroomTeacher, "Teacher").andExpect(status().isOk());
    }

    @Test
    void teacherOfTheSubject_readsIt() throws Exception {
        sheet(classGroup, "1", subjectTeacher, "Teacher").andExpect(status().isOk());
    }

    @Test
    void teacherOfAnotherCourse_isRefused() throws Exception {
        sheet(classGroup, "1", strangerTeacher, "Teacher").andExpect(status().isForbidden());
    }

    @Test
    void director_readsIt() throws Exception {
        sheet(classGroup, "1", director, "Director").andExpect(status().isOk());
    }

    /**
     * The Secretary reads neither the criteria nor the item scores this sheet is made of — both
     * routes are Director and Teacher only in SecurityConfig — so the sheet does not open them a
     * side door.
     */
    @Test
    void secretary_isRefusedLikeOnTheReadsTheSheetReplaces() throws Exception {
        UUID secretary = seedUser("Secretary", false);

        sheet(classGroup, "1", secretary, "Secretary").andExpect(status().isForbidden());
        mvc.perform(
                        get("/api/criteria")
                                .param("id_class_group", classGroup.toString())
                                .param("trimester", "1")
                                .header(
                                        "Authorization",
                                        "Bearer " + tokenFor(secretary, "Secretary")))
                .andExpect(status().isForbidden());
    }

    @Test
    void teacherOfAPastGestion_isRefused() throws Exception {
        jdbc.update("UPDATE academic_years SET closed_at = now() WHERE year = 2025");
        UUID pastCourse = seedCourse(subjectTeacher, "B", academicYearId(2025));
        UUID pastGroup = seedClassGroup(pastCourse, subjectTeacher, "Matematicas");

        sheet(pastGroup, "1", subjectTeacher, "Teacher").andExpect(status().isForbidden());
        sheet(pastGroup, "1", director, "Director").andExpect(status().isOk());
    }

    @Test
    void anUnknownClassGroup_isEmptyForTheDirectorAndRefusedForATeacher() throws Exception {
        // What the criteria list already does: the Director's guard does not look the group up,
        // and the teacher's does and owns nothing it cannot find.
        UUID unknown = UUID.randomUUID();

        JsonNode sheet = body(sheet(unknown, "1", director, "Director").andExpect(status().isOk()));
        assertThat(sheet.get("criteria")).isEmpty();
        sheet(unknown, "1", subjectTeacher, "Teacher").andExpect(status().isForbidden());
    }

    @Test
    void aTrimesterOutsideTheSchoolYear_isABadRequest() throws Exception {
        sheet(classGroup, "4", director, "Director").andExpect(status().isBadRequest());
        sheet(classGroup, "0", director, "Director").andExpect(status().isBadRequest());
    }

    @Test
    void costsTheSameFewStatements_howeverLargeTheSheet() {
        UUID small = seedClassGroup(course, subjectTeacher, "Lenguaje");
        UUID smallCriterion = seedCriterion(small, 1, "Being", "Puntualidad");
        seedCriterionScore(enrollment, smallCriterion, 9);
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
                "UPDATE assessment_scores SET created_by = ?, updated_by = ?",
                subjectTeacher,
                subjectTeacher);
        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);

        stats.clear();
        assertThat(sheetService.sheet(small, 1).scores()).hasSize(1);
        long forOneScore = stats.getPrepareStatementCount();

        stats.clear();
        assertThat(sheetService.sheet(classGroup, 1).scores()).hasSize(40);
        long forFortyScores = stats.getPrepareStatementCount();

        // Criteria, items, scores, author names and the authors' role.
        assertThat(forFortyScores).isEqualTo(forOneScore).isLessThanOrEqualTo(5);
    }
}
