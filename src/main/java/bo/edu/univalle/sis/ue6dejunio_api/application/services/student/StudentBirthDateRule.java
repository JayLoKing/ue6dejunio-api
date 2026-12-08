package bo.edu.univalle.sis.ue6dejunio_api.application.services.student;

import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.ValidationException;
import java.time.LocalDate;
import java.time.Period;

/**
 * The school-age rule for a birth date typed in by hand: in the past, and between {@value #MIN_AGE}
 * and {@value #MAX_AGE} full years old on {@code today}.
 *
 * <p>It applies to the manual paths only (the single enrolment form and the student edit). A roster
 * import carries the record as the ministry or the school holds it, and one odd date there must not
 * block the whole class, so the import use case never calls it.
 */
public final class StudentBirthDateRule {

    static final int MIN_AGE = 4;
    static final int MAX_AGE = 25;

    private StudentBirthDateRule() {}

    /** An absent birth date passes: the field is optional. */
    public static void requireSchoolAge(LocalDate birthDate, LocalDate today) {
        if (birthDate == null) {
            return;
        }
        if (!birthDate.isBefore(today)) {
            throw new ValidationException("La fecha de nacimiento debe ser una fecha pasada");
        }
        int age = Period.between(birthDate, today).getYears();
        if (age < MIN_AGE || age > MAX_AGE) {
            throw new ValidationException(
                    "La edad del estudiante debe estar entre "
                            + MIN_AGE
                            + " y "
                            + MAX_AGE
                            + " años según la fecha de nacimiento");
        }
    }
}
