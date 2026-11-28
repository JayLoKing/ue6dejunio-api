package bo.edu.univalle.sis.ue6dejunio_api.infrastructure.web.dto;

import bo.edu.univalle.sis.ue6dejunio_api.domain.models.user.Emails;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The email is normalized on construction, before Bean Validation runs: {@code @Email} rejects
 * surrounding whitespace, so a space pasted along with the address would otherwise end in a 400
 * instead of a login.
 *
 * <p>The password is never trimmed into something the person did not type. No password the system
 * accepts can contain whitespace, so one that does is refused here with a message that says so,
 * instead of reaching the lookup and coming back as a wrong password. Only that rule applies: the
 * strength policy governs a password being chosen, not one being presented. Whitespace means any
 * Unicode whitespace: {@code (?U)} widens Java's ASCII-only class so a non-breaking space is
 * refused too, as {@link bo.edu.univalle.sis.ue6dejunio_api.domain.models.user.PasswordPolicy}
 * does.
 */
public record LoginRequest(
        @NotBlank @Email @Size(max = 100) String email,
        @NotBlank
                @Size(
                        min = 6,
                        max = 100,
                        message = "La contraseña debe tener entre 6 y 100 caracteres.")
                @Pattern(regexp = "(?U)^\\S*$", message = "La contraseña no puede tener espacios.")
                String password) {

    public LoginRequest {
        email = Emails.normalize(email);
    }
}
