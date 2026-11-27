package bo.edu.univalle.sis.ue6dejunio_api.infrastructure.web.dto;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Every standard constraint the request DTOs use without a {@code message} answers in Spanish, even
 * on a machine whose default locale is English — the case where Hibernate Validator's own English
 * bundle would otherwise win.
 */
class ValidationMessagesTest {

    record Everything(
            @NotNull Integer notNull,
            @NotBlank String notBlank,
            @NotEmpty List<String> notEmpty,
            @Size(max = 3) String shortText,
            @Size(min = 2, max = 5) String boundedText,
            @Min(1) Integer min,
            @Max(3) Integer max,
            @DecimalMin("0.0") BigDecimal decimalMin,
            @DecimalMax("100.0") BigDecimal decimalMax,
            @Positive Integer positive,
            @Past LocalDate past,
            @Email String email,
            @Pattern(regexp = "[A-Z]") String pattern) {}

    @Test
    void everyStandardMessage_isSpanish_underAnEnglishDefaultLocale() {
        Locale previous = Locale.getDefault();
        Locale.setDefault(Locale.ENGLISH);
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Everything invalid =
                    new Everything(
                            null,
                            " ",
                            List.of(),
                            "abcd",
                            "a",
                            0,
                            4,
                            new BigDecimal("-1"),
                            new BigDecimal("101"),
                            0,
                            LocalDate.now().plusDays(1),
                            "not-an-email",
                            "a");

            Map<String, String> messages =
                    factory.getValidator().validate(invalid).stream()
                            .collect(
                                    Collectors.toMap(
                                            v -> v.getPropertyPath().toString(),
                                            ConstraintViolation::getMessage));

            assertThat(messages)
                    .containsEntry("notNull", "Este campo es obligatorio.")
                    .containsEntry("notBlank", "Este campo es obligatorio.")
                    .containsEntry("notEmpty", "Este campo es obligatorio.")
                    .containsEntry("shortText", "La longitud máxima es 3.")
                    .containsEntry("boundedText", "La longitud debe estar entre 2 y 5.")
                    .containsEntry("min", "Debe ser como mínimo 1.")
                    .containsEntry("max", "Debe ser como máximo 3.")
                    .containsEntry("decimalMin", "Debe ser como mínimo 0.0.")
                    .containsEntry("decimalMax", "Debe ser como máximo 100.0.")
                    .containsEntry("positive", "Debe ser un número mayor que cero.")
                    .containsEntry("past", "Debe ser una fecha anterior a hoy.")
                    .containsEntry("email", "Ingresa un correo electrónico válido.")
                    .containsEntry("pattern", "El formato no es válido.");
        } finally {
            Locale.setDefault(previous);
        }
    }
}
