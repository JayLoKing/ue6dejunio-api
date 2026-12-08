package bo.edu.univalle.sis.ue6dejunio_api.application.student;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bo.edu.univalle.sis.ue6dejunio_api.application.services.student.StudentBirthDateRule;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.ValidationException;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** A student typed in by hand is of school age: between 4 and 25 full years old today. */
class StudentBirthDateRuleTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 8);

    @Test
    void anAbsentBirthDate_passes() {
        assertThatCode(() -> StudentBirthDateRule.requireSchoolAge(null, TODAY))
                .doesNotThrowAnyException();
    }

    @Test
    void todayOrLater_isRefusedAsNotPast() {
        assertThatThrownBy(() -> StudentBirthDateRule.requireSchoolAge(TODAY, TODAY))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("pasada");
        assertThatThrownBy(() -> StudentBirthDateRule.requireSchoolAge(TODAY.plusDays(1), TODAY))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void exactlyFourYearsOld_passes() {
        assertThatCode(
                        () ->
                                StudentBirthDateRule.requireSchoolAge(
                                        LocalDate.of(2022, 12, 8), TODAY))
                .doesNotThrowAnyException();
    }

    @Test
    void oneDayShortOfFour_isRefused() {
        assertThatThrownBy(
                        () ->
                                StudentBirthDateRule.requireSchoolAge(
                                        LocalDate.of(2022, 12, 9), TODAY))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("entre 4 y 25");
    }

    @Test
    void twentyFiveYearsOld_passes_andTwentySix_isRefused() {
        assertThatCode(
                        () ->
                                StudentBirthDateRule.requireSchoolAge(
                                        LocalDate.of(2000, 12, 9), TODAY))
                .doesNotThrowAnyException();
        assertThatThrownBy(
                        () ->
                                StudentBirthDateRule.requireSchoolAge(
                                        LocalDate.of(2000, 12, 8), TODAY))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("entre 4 y 25");
    }

    @Test
    void aBirthDateIn1999_isRefused() {
        assertThatThrownBy(
                        () ->
                                StudentBirthDateRule.requireSchoolAge(
                                        LocalDate.of(1999, 5, 1), TODAY))
                .isInstanceOf(ValidationException.class);
    }
}
