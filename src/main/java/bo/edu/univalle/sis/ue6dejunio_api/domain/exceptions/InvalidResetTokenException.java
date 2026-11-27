package bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions;

public class InvalidResetTokenException extends DomainException {
    public InvalidResetTokenException() {
        super(
                "El enlace para restablecer la contraseña no es válido o ya venció. Solicita uno"
                        + " nuevo desde «¿Olvidaste tu contraseña?».");
    }
}
