package bo.edu.univalle.sis.ue6dejunio_api.domain.ports.assessment;

import bo.edu.univalle.sis.ue6dejunio_api.domain.models.assessment.AssessmentScore;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.assessment.DimensionAvg;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IAssessmentScoreDomain {
    AssessmentScore upsertForEvent(
            UUID courseEnrollmentId, UUID eventId, BigDecimal score, UUID actorId);

    AssessmentScore upsertForCriterion(
            UUID courseEnrollmentId, UUID criterionId, BigDecimal score, UUID actorId);

    Optional<AssessmentScore> findById(UUID id);

    List<AssessmentScore> listByEvent(UUID eventId);

    /** Direct scores of one criterion across the whole roster, mirroring {@link #listByEvent}. */
    List<AssessmentScore> listByCriterion(UUID criterionId);

    List<AssessmentScore> listByCourseEnrollment(UUID courseEnrollmentId);

    /**
     * Every score of the subject and trimester across the whole roster: the ones on its activity
     * items and the ones on its directly scored criteria, what {@link #listByEvent} and {@link
     * #listByCriterion} return for all its targets together.
     */
    List<AssessmentScore> listByClassGroupAndTrimester(UUID classGroupId, Integer trimester);

    /**
     * Average of each dimension over its criteria, not over its raw scores: every criterion first
     * averages its own activity items, and only then do the criteria average into the dimension. A
     * criterion with ten items therefore weighs the same as one scored directly.
     */
    List<DimensionAvg> dimensionAverages(
            UUID courseEnrollmentId, UUID classGroupId, Integer trimester);

    UUID courseOfCourseEnrollment(UUID courseEnrollmentId);

    /**
     * Whether the school has taken this enrolment off the roll.
     *
     * <p>Asked of the enrolment and not of the student: the UNIQUE on course enrolments is per
     * course, so the same student can hold a live seat in one course and a closed one in another.
     * Answering from the student's own status would refuse a mark in the course they still attend.
     */
    boolean courseEnrollmentIsWithdrawn(UUID courseEnrollmentId);

    void deleteById(UUID id);
}
