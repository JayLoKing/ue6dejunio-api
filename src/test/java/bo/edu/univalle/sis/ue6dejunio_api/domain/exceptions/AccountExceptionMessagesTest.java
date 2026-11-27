package bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The account failures a person meets at the door say what happened and what to do next. */
class AccountExceptionMessagesTest {

    @Test
    void anInactiveAccount_pointsToTheDirector() {
        assertThat(new UserInactiveException().getMessage())
                .isEqualTo(
                        "Tu cuenta está desactivada. Comunícate con el Director para"
                                + " reactivarla.");
    }

    @Test
    void anInvalidResetLink_tellsHowToGetANewOne() {
        assertThat(new InvalidResetTokenException().getMessage())
                .isEqualTo(
                        "El enlace para restablecer la contraseña no es válido o ya venció."
                                + " Solicita uno nuevo desde «¿Olvidaste tu contraseña?».");
    }
}
