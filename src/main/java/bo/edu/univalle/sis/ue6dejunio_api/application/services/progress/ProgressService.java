package bo.edu.univalle.sis.ue6dejunio_api.application.services.progress;

import bo.edu.univalle.sis.ue6dejunio_api.application.services.academicyear.ClosedYearGuard;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.ConflictException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.ResourceNotFoundException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.ValidationException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.course.Course;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.pdc.Pdc;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.pdc.PdcStatus;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.progress.CreateProgressCommand;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.progress.PlanProgress;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.course.ICourseDomain;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.pdc.IPdcDomain;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.progress.IProgressDomain;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.progress.IProgressService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProgressService implements IProgressService {

    private final IProgressDomain progressDomain;
    private final ClosedYearGuard closedYearGuard;
    private final IPdcDomain pdcDomain;
    private final ICourseDomain courseDomain;
    private final Clock clock;

    public ProgressService(
            IProgressDomain progressDomain,
            ClosedYearGuard closedYearGuard,
            IPdcDomain pdcDomain,
            ICourseDomain courseDomain,
            Clock clock) {
        this.pdcDomain = pdcDomain;
        this.courseDomain = courseDomain;
        this.clock = clock;
        this.progressDomain = progressDomain;
        this.closedYearGuard = closedYearGuard;
    }

    /**
     * Records progress on a plan. Progress measures the delivery of a plan the director already
     * approved, so any other status is a business conflict (409), checked after the closed-year
     * guard so a closed gestión keeps its own message.
     */
    @Override
    @Transactional
    public PlanProgress create(CreateProgressCommand c) {
        String status =
                progressDomain
                        .findPlanStatus(c.planId())
                        .orElseThrow(() -> new ResourceNotFoundException("PDC", c.planId()));
        closedYearGuard.requireOpenForPlan(c.planId());
        if (!PdcStatus.APPROVED.equals(status)) {
            throw new ConflictException("Solo se puede registrar avance de un PDC aprobado.");
        }
        if (c.progressDate() != null) {
            requireCoherentDate(c.planId(), c.progressDate());
        }
        return progressDomain.create(
                c.planId(),
                c.progressDate(),
                c.advancedContent(),
                c.percentage(),
                c.observations(),
                c.createdBy());
    }

    /**
     * Progress reports what was already delivered: not a day still to come, not a day before the
     * plan began, and not outside the gestión the plan belongs to. A date left out is defaulted by
     * the write and needs no check.
     */
    private void requireCoherentDate(UUID planId, LocalDate date) {
        if (date.isAfter(LocalDate.now(clock))) {
            throw new ValidationException("La fecha del avance no puede ser futura");
        }
        Pdc plan = pdcDomain.findById(planId).orElse(null);
        if (plan == null) {
            return;
        }
        if (plan.getPeriodStart() != null && date.isBefore(plan.getPeriodStart())) {
            throw new ValidationException(
                    "La fecha del avance no puede ser anterior al inicio del PDC ("
                            + plan.getPeriodStart()
                            + ")");
        }
        courseDomain
                .findById(plan.getCourseId())
                .map(Course::year)
                .filter(year -> year != date.getYear())
                .ifPresent(
                        year -> {
                            throw new ValidationException(
                                    "La fecha del avance debe estar dentro de la gestión " + year);
                        });
    }

    @Override
    @Transactional(readOnly = true)
    public List<PlanProgress> listByPlan(UUID planId) {
        return progressDomain.listByPlan(planId);
    }
}
