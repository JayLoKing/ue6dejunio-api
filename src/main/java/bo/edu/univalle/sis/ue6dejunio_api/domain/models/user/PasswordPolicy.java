package bo.edu.univalle.sis.ue6dejunio_api.domain.models.user;

/**
 * The one rule for a password a person chooses for themselves.
 *
 * <p>At least eight characters and no whitespace at all, with an uppercase letter, a lowercase
 * letter, a digit and a special character. A special character is anything that is not a letter, a
 * digit or whitespace, so a space can neither satisfy that requirement nor slip into the password:
 * a trailing space typed by accident would otherwise be part of a secret nobody can retype. The web
 * shows the same requirements as a checklist under the field; the API enforces them because the web
 * is not the only thing that can post a body.
 *
 * <p>Compile-time constants, so a request DTO can name them inside {@code @Pattern} and every form
 * that sets a password reads the rule from here rather than from a copy that drifts. The temporary
 * password the school generates meets it too, so the first change is never asked for something the
 * account it replaces did not have.
 *
 * <p>It governs only a password being chosen. Logging in and confirming the current password do not
 * check its strength, so a weaker password set under an older rule still works until its owner
 * changes it. The login does refuse whitespace on its own, since no stored password contains any.
 */
public final class PasswordPolicy {

    /**
     * {@code (?U)} turns on {@code UNICODE_CHARACTER_CLASS}, without which Java's whitespace class
     * is ASCII-only: a non-breaking space pasted from a document would pass as a special character
     * and stay in the password. The letter and digit ranges are literal, so they stay ASCII as the
     * web defines them.
     */
    public static final String REGEX =
            "(?U)^(?=[^A-Z]*[A-Z])(?=[^a-z]*[a-z])(?=[^0-9]*[0-9])(?=[A-Za-z0-9\\s]*[^A-Za-z0-9\\s])"
                    + "\\S{8,}$";

    public static final String MESSAGE =
            "La contraseña debe tener al menos 8 caracteres, sin espacios, con una mayúscula, una"
                    + " minúscula, un número y un carácter especial.";

    private PasswordPolicy() {}
}
