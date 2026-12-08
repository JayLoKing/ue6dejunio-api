package bo.edu.univalle.sis.ue6dejunio_api.application.progress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import bo.edu.univalle.sis.ue6dejunio_api.application.services.academicyear.ClosedYearGuard;
import bo.edu.univalle.sis.ue6dejunio_api.application.services.progress.ProgressService;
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
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ProgressServiceTest {

    @Mock private IProgressDomain progressDomain;
    @Mock private ClosedYearGuard closedYearGuard;
    @Mock private IPdcDomain pdcDomain;
    @Mock private ICourseDomain courseDomain;

    private final Clock clock =
            Clock.fixed(Instant.parse("2026-12-08T15:00:00Z"), ZoneId.of("America/La_Paz"));

    private final UUID planId = UUID.randomUUID();

    private CreateProgressCommand command() {
        return new CreateProgressCommand(
                planId,
                LocalDate.of(2026, 3, 1),
                "Tema 1",
                BigDecimal.TEN,
                null,
                UUID.randomUUID());
    }

    private ProgressService service() {
        return new ProgressService(progressDomain, closedYearGuard, pdcDomain, courseDomain, clock);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Draft", "Published", "Under Review", "With Observations"})
    void create_onAPlanThatIsNotApproved_isRefusedBeforeAnyWrite(String status) {
        when(progressDomain.findPlanStatus(planId)).thenReturn(Optional.of(status));

        assertThatThrownBy(() -> service().create(command()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("aprobado");

        verify(progressDomain, never()).create(any(), any(), any(), any(), any(), any());
    }

    @Test
    void create_onAnApprovedPlan_writesTheProgress() {
        when(progressDomain.findPlanStatus(planId)).thenReturn(Optional.of(PdcStatus.APPROVED));
        PlanProgress saved = org.mockito.Mockito.mock(PlanProgress.class);
        when(progressDomain.create(any(), any(), any(), any(), any(), any())).thenReturn(saved);

        assertThat(service().create(command())).isSameAs(saved);

        verify(closedYearGuard).requireOpenForPlan(planId);
    }

    @Test
    void create_onAMissingPlan_isNotFound() {
        when(progressDomain.findPlanStatus(planId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().create(command()))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(progressDomain, never()).create(any(), any(), any(), any(), any(), any());
    }

    // ---- the progress date --------------------------------------------------------------------

    private final UUID courseId = UUID.randomUUID();

    private CreateProgressCommand on(LocalDate date) {
        return new CreateProgressCommand(
                planId, date, "Tema 1", BigDecimal.TEN, null, UUID.randomUUID());
    }

    /** An approved plan of the 2026 gestión that starts on 3 August. */
    private void approvedPlanFromAugust3() {
        when(progressDomain.findPlanStatus(planId)).thenReturn(Optional.of(PdcStatus.APPROVED));
        // Lenient: a refused date stops before the later lookups.
        lenient()
                .when(pdcDomain.findById(planId))
                .thenReturn(
                        Optional.of(
                                Pdc.builder()
                                        .id(planId)
                                        .courseId(courseId)
                                        .periodStart(LocalDate.of(2026, 8, 3))
                                        .periodEnd(LocalDate.of(2026, 8, 28))
                                        .build()));
        lenient()
                .when(courseDomain.findById(courseId))
                .thenReturn(
                        Optional.of(
                                new Course(
                                        courseId, 1, "Primero", 1, "A", 9, 2026, null, null, true,
                                        false)));
    }

    @Test
    void create_aDateInTheFuture_isRefused() {
        approvedPlanFromAugust3();

        assertThatThrownBy(() -> service().create(on(LocalDate.of(2026, 12, 9))))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("futura");
        verify(progressDomain, never()).create(any(), any(), any(), any(), any(), any());
    }

    @Test
    void create_aDateBeforeThePlanStarts_isRefused() {
        approvedPlanFromAugust3();

        assertThatThrownBy(() -> service().create(on(LocalDate.of(2026, 8, 2))))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("inicio del PDC");
        verify(progressDomain, never()).create(any(), any(), any(), any(), any(), any());
    }

    @Test
    void create_aDateOutsideTheGestionYear_isRefused() {
        approvedPlanFromAugust3();
        // Past and after the plan's start, but in a different calendar year than the gestión's.
        when(pdcDomain.findById(planId))
                .thenReturn(
                        Optional.of(
                                Pdc.builder()
                                        .id(planId)
                                        .courseId(courseId)
                                        .periodStart(LocalDate.of(2025, 12, 1))
                                        .periodEnd(LocalDate.of(2025, 12, 20))
                                        .build()));

        assertThatThrownBy(() -> service().create(on(LocalDate.of(2025, 12, 10))))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("gestión 2026");
    }

    @Test
    void create_todayOnAPlanAlreadyStarted_isWritten() {
        approvedPlanFromAugust3();
        PlanProgress saved = org.mockito.Mockito.mock(PlanProgress.class);
        when(progressDomain.create(any(), any(), any(), any(), any(), any())).thenReturn(saved);

        assertThat(service().create(on(LocalDate.of(2026, 12, 8)))).isSameAs(saved);
    }

    /** No date sent: the write keeps defaulting it, and there is nothing to check. */
    @Test
    void create_withoutADate_isNotChecked() {
        when(progressDomain.findPlanStatus(planId)).thenReturn(Optional.of(PdcStatus.APPROVED));
        PlanProgress saved = org.mockito.Mockito.mock(PlanProgress.class);
        when(progressDomain.create(any(), any(), any(), any(), any(), any())).thenReturn(saved);

        assertThat(service().create(on(null))).isSameAs(saved);
        verify(pdcDomain, never()).findById(any());
    }
}
