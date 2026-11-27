package bo.edu.univalle.sis.ue6dejunio_api.infrastructure.repositories;

import bo.edu.univalle.sis.ue6dejunio_api.infrastructure.entities.AssessmentEventEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JpaAssessmentEventRepository extends JpaRepository<AssessmentEventEntity, UUID> {
    List<AssessmentEventEntity> findByCriterion_IdOrderByCreatedAt(UUID criterionId);

    boolean existsByCriterion_Id(UUID criterionId);

    long countByCriterion_Id(UUID criterionId);

    /**
     * Every activity item of one subject and trimester, grouped by criterion in the order the
     * criteria list uses and, inside each criterion, in creation order like {@link
     * #findByCriterion_IdOrderByCreatedAt}. The ids close each tie so the order never flips between
     * two reads.
     *
     * <p>The graph is what keeps this one statement: {@code criterion} is EAGER, and without it
     * every item would fetch its criterion on its own. Being a fetch graph it also leaves the
     * criterion's class group as a proxy, which is enough, since only its id is read.
     */
    @EntityGraph(attributePaths = {"criterion"})
    @Query(
            """
        SELECT e FROM AssessmentEventEntity e
        JOIN e.criterion c
        WHERE c.classGroup.id = :classGroupId AND c.trimester = :trimester
        ORDER BY c.dimension, c.name, c.id, e.createdAt, e.id
        """)
    List<AssessmentEventEntity> findByClassGroupAndTrimester(
            @Param("classGroupId") UUID classGroupId, @Param("trimester") Integer trimester);
}
