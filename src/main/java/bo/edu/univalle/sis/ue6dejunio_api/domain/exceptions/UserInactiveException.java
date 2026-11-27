package bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions;

public class UserInactiveException extends DomainException {
    public UserInactiveException() {
        super("Tu cuenta está desactivada. Comunícate con el Director para reactivarla.");
    }
}
