package bo.edu.univalle.sis.ue6dejunio_api.application.trimesterperiod;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import bo.edu.univalle.sis.ue6dejunio_api.application.services.academicyear.ClosedYearGuard;
import bo.edu.univalle.sis.ue6dejunio_api.application.services.trimesterperiod.TrimesterPeriodService;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.ConflictException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.DuplicateResourceException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.ResourceNotFoundException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.ValidationException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.catalog.AcademicYearItem;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.trimesterperiod.CreateTrimesterPeriodCommand;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.trimesterperiod.TrimesterPeriod;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.trimesterperiod.UpdateTrimesterPeriodCommand;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.academicyear.IAcademicYearDomain;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.trimesterperiod.ITrimesterPeriodDomain;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Pure validation logic for Director-configured trimester periods: duplicate (year,trimester),
 * overlap between periods of the same year, and date-range sanity. DB-independent (mocked port).
 */
@ExtendWith(MockitoExtension.class)
class TrimesterPeriodServiceTest {

    @Mock private ITrimesterPeriodDomain domain;
    @Mock private ClosedYearGuard closedYearGuard;
    @Mock private IAcademicYearDomain years;

    private TrimesterPeriodService service;
    private static final Integer YEAR_ID = 1;

    @BeforeEach
    void setUp() {
        service = new TrimesterPeriodService(domain, closedYearGuard, years);
        lenient()
                .when(years.findItem(YEAR_ID))
                .thenReturn(Optional.of(new AcademicYearItem(YEAR_ID, 2026, true, false)));
    }

    private static CreateTrimesterPeriodCommand create(int trimester, String start, String end) {
        return new CreateTrimesterPeriodCommand(
                YEAR_ID, trimester, LocalDate.parse(start), LocalDate.parse(end));
    }

    private void yearHasNoOtherTrimester(int trimester, TrimesterPeriod... siblings) {
        when(domain.academicYearExists(YEAR_ID)).thenReturn(true);
        lenient()
                .when(domain.existsByAcademicYearAndTrimester(YEAR_ID, trimester))
                .thenReturn(false);
        lenient().when(domain.findByAcademicYear(YEAR_ID)).thenReturn(List.of(siblings));
    }

    @Test
    void create_startBeforeTheGestionYear_isRefusedAndSavesNothing() {
        yearHasNoOtherTrimester(1);

        assertThatThrownBy(() -> service.create(create(1, "2025-12-20", "2026-04-30")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("gestión 2026");
        verify(domain, never()).save(any(), anyInt(), any(), any());
    }

    @Test
    void create_endAfterTheGestionYear_isRefused() {
        yearHasNoOtherTrimester(3);

        assertThatThrownBy(() -> service.create(create(3, "2026-09-01", "2027-01-10")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("gestión 2026");
    }

    @Test
    void create_onTheFirstAndLastDayOfTheYear_isAllowed() {
        yearHasNoOtherTrimester(1);
        when(domain.save(YEAR_ID, 1, LocalDate.parse("2026-01-01"), LocalDate.parse("2026-12-31")))
                .thenReturn(period(UUID.randomUUID(), 1, "2026-01-01", "2026-12-31"));

        TrimesterPeriod result = service.create(create(1, "2026-01-01", "2026-12-31"));

        assertThat(result.trimester()).isEqualTo(1);
    }

    @Test
    void create_secondTrimesterBeforeTheFirst_isRefused() {
        yearHasNoOtherTrimester(2, period(UUID.randomUUID(), 1, "2026-06-01", "2026-08-31"));

        assertThatThrownBy(() -> service.create(create(2, "2026-02-01", "2026-05-31")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("trimestre 1");
        verify(domain, never()).save(any(), anyInt(), any(), any());
    }

    @Test
    void create_secondTrimesterAfterTheThird_isRefused() {
        yearHasNoOtherTrimester(2, period(UUID.randomUUID(), 3, "2026-02-01", "2026-05-31"));

        assertThatThrownBy(() -> service.create(create(2, "2026-06-01", "2026-08-31")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("trimestre 3");
    }

    @Test
    void update_firstTrimesterMovedAfterTheSecond_isRefused() {
        UUID id = UUID.randomUUID();
        TrimesterPeriod t1 = period(id, 1, "2026-02-01", "2026-05-31");
        when(domain.findById(id)).thenReturn(Optional.of(t1));
        when(domain.findByAcademicYear(YEAR_ID))
                .thenReturn(List.of(t1, period(UUID.randomUUID(), 2, "2026-06-01", "2026-08-31")));

        assertThatThrownBy(() -> service.update(id, range("2026-09-01", "2026-11-30")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("trimestre 2");
        verify(domain, never()).update(any(), any(), any());
    }

    @Test
    void update_outsideTheGestionYear_isRefused() {
        UUID id = UUID.randomUUID();
        when(domain.findById(id))
                .thenReturn(Optional.of(period(id, 1, "2026-02-01", "2026-05-31")));

        assertThatThrownBy(() -> service.update(id, range("1999-02-01", "2026-05-31")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("gestión 2026");
        verify(domain, never()).update(any(), any(), any());
    }

    private static TrimesterPeriod period(UUID id, int trimester, String start, String end) {
        return new TrimesterPeriod(
                id, YEAR_ID, trimester, LocalDate.parse(start), LocalDate.parse(end));
    }

    @Test
    void create_unknownAcademicYear_throwsNotFound() {
        when(domain.academicYearExists(YEAR_ID)).thenReturn(false);

        assertThatThrownBy(
                        () ->
                                service.create(
                                        new CreateTrimesterPeriodCommand(
                                                YEAR_ID,
                                                1,
                                                LocalDate.parse("2026-02-01"),
                                                LocalDate.parse("2026-05-31"))))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void create_endBeforeStart_throwsValidation() {
        when(domain.academicYearExists(YEAR_ID)).thenReturn(true);

        assertThatThrownBy(
                        () ->
                                service.create(
                                        new CreateTrimesterPeriodCommand(
                                                YEAR_ID,
                                                1,
                                                LocalDate.parse("2026-05-31"),
                                                LocalDate.parse("2026-02-01"))))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void create_duplicateYearAndTrimester_throwsDuplicate() {
        when(domain.academicYearExists(YEAR_ID)).thenReturn(true);
        when(domain.existsByAcademicYearAndTrimester(YEAR_ID, 1)).thenReturn(true);

        assertThatThrownBy(
                        () ->
                                service.create(
                                        new CreateTrimesterPeriodCommand(
                                                YEAR_ID,
                                                1,
                                                LocalDate.parse("2026-02-01"),
                                                LocalDate.parse("2026-05-31"))))
                .isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void create_overlapsExistingPeriod_throwsConflict() {
        when(domain.academicYearExists(YEAR_ID)).thenReturn(true);
        when(domain.existsByAcademicYearAndTrimester(YEAR_ID, 2)).thenReturn(false);
        when(domain.findByAcademicYear(YEAR_ID))
                .thenReturn(List.of(period(UUID.randomUUID(), 1, "2026-02-01", "2026-05-31")));

        // Overlaps T1 by one day (05-31).
        assertThatThrownBy(
                        () ->
                                service.create(
                                        new CreateTrimesterPeriodCommand(
                                                YEAR_ID,
                                                2,
                                                LocalDate.parse("2026-05-31"),
                                                LocalDate.parse("2026-08-31"))))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void create_adjacentNonOverlappingPeriod_succeeds() {
        when(domain.academicYearExists(YEAR_ID)).thenReturn(true);
        when(domain.existsByAcademicYearAndTrimester(YEAR_ID, 2)).thenReturn(false);
        when(domain.findByAcademicYear(YEAR_ID))
                .thenReturn(List.of(period(UUID.randomUUID(), 1, "2026-02-01", "2026-05-31")));
        when(domain.save(YEAR_ID, 2, LocalDate.parse("2026-06-01"), LocalDate.parse("2026-08-31")))
                .thenReturn(period(UUID.randomUUID(), 2, "2026-06-01", "2026-08-31"));

        TrimesterPeriod result =
                service.create(
                        new CreateTrimesterPeriodCommand(
                                YEAR_ID,
                                2,
                                LocalDate.parse("2026-06-01"),
                                LocalDate.parse("2026-08-31")));

        assertThat(result.trimester()).isEqualTo(2);
    }

    @Test
    void update_overlapsOtherPeriod_throwsConflict_excludingItself() {
        UUID id = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        when(domain.findById(id))
                .thenReturn(Optional.of(period(id, 2, "2026-06-01", "2026-08-31")));
        when(domain.findByAcademicYear(YEAR_ID))
                .thenReturn(
                        List.of(
                                period(id, 2, "2026-06-01", "2026-08-31"),
                                period(otherId, 3, "2026-09-01", "2026-11-30")));

        assertThatThrownBy(
                        () ->
                                service.update(
                                        id,
                                        new UpdateTrimesterPeriodCommand(
                                                LocalDate.parse("2026-06-01"),
                                                LocalDate.parse("2026-09-01"))))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void update_notOverlappingOthers_succeeds_evenThoughItOverlapsItself() {
        UUID id = UUID.randomUUID();
        when(domain.findById(id))
                .thenReturn(Optional.of(period(id, 1, "2026-02-01", "2026-05-31")));
        when(domain.findByAcademicYear(YEAR_ID))
                .thenReturn(List.of(period(id, 1, "2026-02-01", "2026-05-31")));
        when(domain.update(id, LocalDate.parse("2026-02-05"), LocalDate.parse("2026-05-25")))
                .thenReturn(period(id, 1, "2026-02-05", "2026-05-25"));

        TrimesterPeriod result =
                service.update(
                        id,
                        new UpdateTrimesterPeriodCommand(
                                LocalDate.parse("2026-02-05"), LocalDate.parse("2026-05-25")));

        assertThat(result.startDate()).isEqualTo(LocalDate.parse("2026-02-05"));
    }

    private UUID stubPeriod(String start, String end) {
        UUID id = UUID.randomUUID();
        TrimesterPeriod p = period(id, 1, start, end);
        when(domain.findById(id)).thenReturn(Optional.of(p));
        when(domain.findByAcademicYear(YEAR_ID)).thenReturn(List.of(p));
        return id;
    }

    private static UpdateTrimesterPeriodCommand range(String start, String end) {
        return new UpdateTrimesterPeriodCommand(LocalDate.parse(start), LocalDate.parse(end));
    }

    @Test
    void update_extendingThePeriod_isAllowedWithoutProbingAttendance() {
        UUID id = stubPeriod("2026-02-10", "2026-05-20");
        when(domain.update(id, LocalDate.parse("2026-02-01"), LocalDate.parse("2026-05-31")))
                .thenReturn(period(id, 1, "2026-02-01", "2026-05-31"));

        service.update(id, range("2026-02-01", "2026-05-31"));

        verify(domain, never()).hasAttendanceLeftOutside(any(), any(), any(), any(), any());
    }

    @Test
    void update_shrinkingWithNoAttendanceInTheRemovedDays_isAllowed() {
        UUID id = stubPeriod("2026-02-01", "2026-05-31");
        LocalDate newEnd = LocalDate.parse("2026-05-15");
        when(domain.hasAttendanceLeftOutside(
                        YEAR_ID,
                        LocalDate.parse("2026-02-01"),
                        LocalDate.parse("2026-05-31"),
                        LocalDate.parse("2026-02-01"),
                        newEnd))
                .thenReturn(false);
        when(domain.update(id, LocalDate.parse("2026-02-01"), newEnd))
                .thenReturn(period(id, 1, "2026-02-01", "2026-05-15"));

        TrimesterPeriod result = service.update(id, range("2026-02-01", "2026-05-15"));

        assertThat(result.endDate()).isEqualTo(newEnd);
    }

    @Test
    void update_shrinkingPastRecordedAttendance_isRefusedAndSavesNothing() {
        UUID id = stubPeriod("2026-02-01", "2026-05-31");
        when(domain.hasAttendanceLeftOutside(any(), any(), any(), any(), any())).thenReturn(true);

        assertThatThrownBy(() -> service.update(id, range("2026-02-01", "2026-05-15")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("No se puede acortar el trimestre");
        verify(domain, never()).update(any(), any(), any());
    }

    @Test
    void update_shiftingAwayFromRecordedAttendance_isRefused() {
        UUID id = stubPeriod("2026-02-01", "2026-05-31");
        // The whole old range moves later: the attendance of February falls outside.
        when(domain.hasAttendanceLeftOutside(
                        YEAR_ID,
                        LocalDate.parse("2026-02-01"),
                        LocalDate.parse("2026-05-31"),
                        LocalDate.parse("2026-03-01"),
                        LocalDate.parse("2026-06-30")))
                .thenReturn(true);

        assertThatThrownBy(() -> service.update(id, range("2026-03-01", "2026-06-30")))
                .isInstanceOf(ConflictException.class);
        verify(domain, never()).update(any(), any(), any());
    }

    @Test
    void update_probesAttendanceOfThePeriodsOwnGestionOnly() {
        UUID id = stubPeriod("2026-02-01", "2026-05-31");
        when(domain.hasAttendanceLeftOutside(any(), any(), any(), any(), any())).thenReturn(false);
        when(domain.update(any(), any(), any()))
                .thenReturn(period(id, 1, "2026-02-01", "2026-05-15"));

        service.update(id, range("2026-02-01", "2026-05-15"));

        verify(domain)
                .hasAttendanceLeftOutside(
                        YEAR_ID,
                        LocalDate.parse("2026-02-01"),
                        LocalDate.parse("2026-05-31"),
                        LocalDate.parse("2026-02-01"),
                        LocalDate.parse("2026-05-15"));
    }

    @Test
    void getById_unknown_throwsNotFound() {
        when(domain.findById(any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getById(UUID.randomUUID()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void delete_unknown_throwsNotFound_withoutCallingDomainDelete() {
        when(domain.findById(any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(UUID.randomUUID()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void delete_withRecordsInThePeriod_isRefusedAndRemovesNothing() {
        UUID id = UUID.randomUUID();
        TrimesterPeriod p = period(id, 1, "2026-02-01", "2026-05-31");
        when(domain.findById(id)).thenReturn(Optional.of(p));
        when(domain.hasRecordedActivity(YEAR_ID, 1, p.startDate(), p.endDate())).thenReturn(true);

        assertThatThrownBy(() -> service.delete(id))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("asistencias o calificaciones");
        verify(domain, never()).delete(any());
    }

    @Test
    void delete_withNoRecords_removesThePeriod() {
        UUID id = UUID.randomUUID();
        TrimesterPeriod p = period(id, 2, "2026-06-01", "2026-08-31");
        when(domain.findById(id)).thenReturn(Optional.of(p));
        when(domain.hasRecordedActivity(YEAR_ID, 2, p.startDate(), p.endDate())).thenReturn(false);

        service.delete(id);

        verify(domain).delete(id);
    }
}
