package bo.edu.univalle.sis.ue6dejunio_api.infrastructure.web.error;

import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.ConflictException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.DuplicateResourceException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.ForbiddenException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.InvalidCredentialsException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.InvalidResetTokenException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.ResourceNotFoundException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.RiskModelRejectedException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.RiskModelUnavailableException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.UserInactiveException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.ValidationException;
import bo.edu.univalle.sis.ue6dejunio_api.infrastructure.web.dto.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    static final String BAD_CREDENTIALS_MESSAGE =
            "Correo o contraseña incorrectos. Revisa que estén bien escritos; si olvidaste tu"
                    + " contraseña, usa «¿Olvidaste tu contraseña?».";
    static final String ACCESS_DENIED_MESSAGE =
            "No tienes permiso para realizar esta acción. Si crees que es un error, comunícate"
                    + " con el Director.";
    static final String SERVER_ERROR_MESSAGE =
            "Ocurrió un error inesperado en el servidor. Intenta de nuevo en unos minutos; si el"
                    + " problema continúa, comunícate con el Director.";
    static final String MODEL_UNAVAILABLE_MESSAGE =
            "El modelo de predicción no está disponible en este momento. Intenta de nuevo en unos"
                    + " minutos.";
    static final String MODEL_REJECTED_MESSAGE =
            "El modelo de predicción no pudo procesar los datos enviados. Intenta de nuevo más"
                    + " tarde; si el problema continúa, comunícate con el Director.";
    static final String DUPLICATE_MESSAGE =
            "Ya existe un registro con esos datos. Revisa que no esté duplicado.";
    static final String UNREADABLE_BODY_MESSAGE =
            "Los datos enviados no tienen el formato esperado. Revisa el formulario e intenta de"
                    + " nuevo.";
    static final String INVALID_INPUT_MESSAGE =
            "Hay datos inválidos en el formulario. Revisa los campos marcados e intenta de nuevo.";
    static final String INVALID_FIELD_FALLBACK = "Este valor no es válido.";
    static final String ROUTE_NOT_FOUND_MESSAGE =
            "La dirección solicitada no existe. Revisa el enlace o vuelve al inicio.";
    static final String METHOD_NOT_ALLOWED_MESSAGE =
            "La operación no está permitida de esta forma. Actualiza la página e intenta de nuevo.";
    static final String MISSING_PARAMETER_MESSAGE =
            "Falta el dato «%s» en la solicitud. Actualiza la página e intenta de nuevo.";
    static final String TYPE_MISMATCH_MESSAGE =
            "El valor «%s» no es válido para «%s». Actualiza la página e intenta de nuevo.";
    static final String BAD_REQUEST_MESSAGE =
            "La solicitud no es válida. Actualiza la página e intenta de nuevo.";
    static final String CLIENT_ERROR_MESSAGE =
            "No se pudo procesar la solicitud. Actualiza la página e intenta de nuevo.";
    static final String TIMEOUT_MESSAGE =
            "El servidor tardó demasiado en responder. Intenta de nuevo en unos minutos.";

    /** Longest raw value echoed back in a type-mismatch message, so a pasted blob stays out. */
    private static final int MAX_ECHOED_VALUE = 40;

    private final boolean includeMessage;
    private final boolean includeBindingErrors;

    public GlobalExceptionHandler(
            @Value("${server.error.include-message:always}") String includeMessage,
            @Value("${server.error.include-binding-errors:always}") String includeBindingErrors) {
        this.includeMessage = !"never".equalsIgnoreCase(includeMessage);
        this.includeBindingErrors = !"never".equalsIgnoreCase(includeBindingErrors);
    }

    @ExceptionHandler({InvalidCredentialsException.class, BadCredentialsException.class})
    public ResponseEntity<ErrorResponse> handleBadCredentials(HttpServletRequest req) {
        return build(HttpStatus.UNAUTHORIZED, "Unauthorized", BAD_CREDENTIALS_MESSAGE, req);
    }

    @ExceptionHandler(UserInactiveException.class)
    public ResponseEntity<ErrorResponse> handleInactive(
            UserInactiveException ex, HttpServletRequest req) {
        return build(HttpStatus.FORBIDDEN, "Forbidden", ex.getMessage(), req);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(HttpServletRequest req) {
        return build(HttpStatus.FORBIDDEN, "Forbidden", ACCESS_DENIED_MESSAGE, req);
    }

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ErrorResponse> handleForbidden(
            ForbiddenException ex, HttpServletRequest req) {
        return build(HttpStatus.FORBIDDEN, "Forbidden", ex.getMessage(), req);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(
            ResourceNotFoundException ex, HttpServletRequest req) {
        return build(HttpStatus.NOT_FOUND, "Not Found", ex.getMessage(), req);
    }

    @ExceptionHandler(DuplicateResourceException.class)
    public ResponseEntity<ErrorResponse> handleDuplicate(
            DuplicateResourceException ex, HttpServletRequest req) {
        return build(HttpStatus.CONFLICT, "Conflict", ex.getMessage(), req);
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ErrorResponse> handleConflict(
            ConflictException ex, HttpServletRequest req) {
        return build(HttpStatus.CONFLICT, "Conflict", ex.getMessage(), req);
    }

    /**
     * The model answered, and refused the batch.
     *
     * <p>Declared before the unavailable handler it extends, because Spring picks the most specific
     * one and these two must not collapse. 502 and not 503: the model is up and reachable, so "try
     * again later" is advice that will never come true. What is wrong is the batch this API
     * assembled, and that is a defect here.
     *
     * <p>The model's own reason goes to the log and not to the caller — it names vectors by index,
     * which means nothing to a teacher and everything to whoever reads the log next.
     */
    @ExceptionHandler(RiskModelRejectedException.class)
    public ResponseEntity<ErrorResponse> handleModelRejected(
            RiskModelRejectedException ex, HttpServletRequest req) {
        log.error("The prediction model refused the batch", ex);
        return build(HttpStatus.BAD_GATEWAY, "Bad Gateway", MODEL_REJECTED_MESSAGE, req);
    }

    /**
     * The prediction model is down, misconfigured, or answering something unreadable.
     *
     * <p>503 and not 500, because nothing here is broken: another service is, and the caller can
     * try again once somebody starts it. A 500 tells the Director his school's system failed and
     * sends him looking in the wrong place.
     */
    @ExceptionHandler(RiskModelUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleModelUnavailable(
            RiskModelUnavailableException ex, HttpServletRequest req) {
        log.error("The prediction model could not be used", ex);
        return build(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Service Unavailable",
                MODEL_UNAVAILABLE_MESSAGE,
                req);
    }

    /** Postgres for "a unique constraint said no". The one integrity failure the caller caused. */
    private static final String UNIQUE_VIOLATION = "23505";

    /** Far past any real wrapping: Hibernate and Spring together add three or four links. */
    private static final int MAX_CAUSE_DEPTH = 20;

    /**
     * A row the database itself turned away — a conflict if the caller caused it, a bug if we did.
     *
     * <p>Where a rule is held by a constraint rather than by a look-before-you-write, the caller
     * who loses the race learns about it from Postgres instead of from the service. Left to the
     * catch-all that arrives as a 500: the caller told the server broke, when what happened is that
     * someone else got there first.
     *
     * <p>But {@link DataIntegrityViolationException} is the parent of every integrity failure
     * Spring translates. A NOT NULL, a foreign key or a check violation is this code writing a row
     * it had no business writing; answering those 409 would send the caller to resolve a conflict
     * that is not theirs, and they would retry forever against a bug that had stopped being logged.
     * So the two are told apart, and only the duplicate is the caller's.
     *
     * <p>The signal is the SQL state, not the exception type, and that is not a preference. Spring
     * translates the same Postgres failure into different types depending on who caught it:
     * JdbcTemplate produces {@code DuplicateKeyException}, Hibernate wraps its own and produces the
     * plain parent. Every write in this application goes through JPA, so a handler keyed on the
     * subclass would answer 500 to every real duplicate. Both paths are pinned by tests.
     *
     * <p>The duplicate is logged at WARN rather than ERROR — losing a race is not an outage — and
     * without the exception, unlike every other line this class writes. Postgres spells a unique
     * violation out as {@code Key (email)=(someone@example.com) already exists}: the values that
     * collided are in the message, and here those values are students and teachers. The method and
     * the path say a duplicate happened and where, which is what the line is for.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDataIntegrity(
            DataIntegrityViolationException ex, HttpServletRequest req) {
        if (!isDuplicate(ex)) {
            logTheFailure(ex, req);
            return build(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Internal Server Error",
                    SERVER_ERROR_MESSAGE,
                    req);
        }
        log.warn(
                "Duplicate rejected by the database on {} {}",
                req.getMethod(),
                req.getRequestURI());
        return build(HttpStatus.CONFLICT, "Conflict", DUPLICATE_MESSAGE, req);
    }

    /**
     * Whether the database turned the row away for being a duplicate.
     *
     * <p>An integrity failure that names no SQL state is not evidence of a conflict, so it is not
     * treated as one: guessing 409 would hand a server bug back as the caller's problem.
     *
     * <p>The walk is bounded rather than guarded against a self-cause. Java already refuses to let
     * an exception cause itself, so that guard covers the case that cannot happen while a cycle
     * through two exceptions — which nothing here builds, but nothing forbids either — would spin
     * forever inside the handler that exists to keep failures from spreading.
     */
    private static boolean isDuplicate(DataIntegrityViolationException ex) {
        if (ex instanceof DuplicateKeyException) {
            return true;
        }
        Throwable cause = ex;
        for (int depth = 0; cause != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (cause instanceof SQLException sql && UNIQUE_VIOLATION.equals(sql.getSQLState())) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    @ExceptionHandler(ValidationException.class)
    public ResponseEntity<ErrorResponse> handleValidationException(
            ValidationException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, "Bad Request", ex.getMessage(), req);
    }

    @ExceptionHandler(InvalidResetTokenException.class)
    public ResponseEntity<ErrorResponse> handleInvalidResetToken(
            InvalidResetTokenException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, "Bad Request", ex.getMessage(), req);
    }

    /**
     * A body the server cannot read at all — malformed JSON, or a name outside an enum's catalog.
     *
     * <p>Unlike most of Spring's web exceptions this one does not implement {@code ErrorResponse},
     * so it reached the catch-all and came back 500: the caller was told the server broke for
     * sending a value the API never accepted. The parser's own message is left out of the body on
     * purpose — it names Java classes and packages, which tells the caller nothing and maps the
     * internals for anyone else.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadableBody(HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, "Bad Request", UNREADABLE_BODY_MESSAGE, req);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(
            MethodArgumentNotValidException ex, HttpServletRequest req) {
        return badRequest(
                ex.getBindingResult().getFieldErrors().stream()
                        .map(
                                fe ->
                                        detail(
                                                fe.getField(),
                                                fe.getDefaultMessage() == null
                                                        ? INVALID_FIELD_FALLBACK
                                                        : fe.getDefaultMessage()))
                        .toList(),
                req);
    }

    /**
     * A request parameter the API refuses, answered 400 rather than 500.
     *
     * <p>Every listing pages with {@code @Min}/{@code @Max} on its parameters and
     * {@code @Validated} on the controller class. That pair validates through the AOP proxy and
     * throws this instead of one of Spring's own {@code ErrorResponse} types, so without a handler
     * it fell through to the catch-all — and asking for more rows than the ceiling allows was
     * reported as a server failure across all fifteen controllers that page this way.
     *
     * <p>Hibernate throws this same type at flush when an entity fails bean validation, which would
     * be a server fault wearing a caller's clothes: the path would name an entity field and this
     * would answer 400 for a mapping bug. It cannot happen here — no entity in this project carries
     * a {@code jakarta.validation} annotation, checked rather than assumed. Should one ever gain
     * them, this handler has to tell the two apart before that stays true.
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponse> handleConstraintViolation(
            ConstraintViolationException ex, HttpServletRequest req) {
        return badRequest(
                ex.getConstraintViolations().stream()
                        .map(
                                v ->
                                        detail(
                                                parameterOf(v.getPropertyPath().toString()),
                                                v.getMessage()))
                        .toList(),
                req);
    }

    /**
     * The parameter the caller sent. A method violation names its path as {@code list.limit} — the
     * method it was validated on, then the parameter — and only the last segment is something the
     * caller can act on.
     */
    private static String parameterOf(String propertyPath) {
        int lastSeparator = propertyPath.lastIndexOf('.');
        return lastSeparator < 0 ? propertyPath : propertyPath.substring(lastSeparator + 1);
    }

    private static Map<String, String> detail(String field, String message) {
        return Map.of("field", field, "message", message);
    }

    private ResponseEntity<ErrorResponse> badRequest(
            List<Map<String, String>> details, HttpServletRequest req) {
        ErrorResponse body =
                ErrorResponse.withDetails(
                        HttpStatus.BAD_REQUEST.value(),
                        "Bad Request",
                        includeMessage ? INVALID_INPUT_MESSAGE : null,
                        req.getRequestURI(),
                        includeBindingErrors ? details : List.of());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    /**
     * The client hung up on a response that was still open — in practice, a browser tab that closed
     * its notification stream and is found out by the next heartbeat.
     *
     * <p>Nothing is written and nothing is logged above debug: the connection is gone, and the
     * response already carries {@code text/event-stream}, so an {@link ErrorResponse} body could
     * not be converted anyway. A {@code null} entity is how Spring is told the request is handled
     * with nothing to send — the same answer its own {@code ResponseEntityExceptionHandler} gives.
     */
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public ResponseEntity<Void> handleResponseNotUsable(HttpServletRequest req) {
        log.debug("Client went away on {} {}", req.getMethod(), req.getRequestURI());
        return null;
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGeneric(Exception ex, HttpServletRequest req) {
        // Spring's own web exceptions already carry the correct status: 404 for a path with no
        // handler, 405 for a wrong method, 415 for an unsupported media type. Flattening them into
        // 500 would report the caller's mistake as a server failure and make every unmapped URL
        // look like an outage.
        if (ex instanceof org.springframework.web.ErrorResponse springError) {
            HttpStatus status = HttpStatus.resolve(springError.getStatusCode().value());
            if (status != null) {
                // Spring naming the status does not make it the caller's fault: a request that
                // times out waiting on an async result comes through here as a 503. What decides
                // whether a failure is worth a log line is the status, not who classified it.
                if (status.is5xxServerError()) {
                    logTheFailure(ex, req);
                }
                return build(status, status.getReasonPhrase(), messageFor(ex, status), req);
            }
        }
        logTheFailure(ex, req);
        return build(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "Internal Server Error",
                SERVER_ERROR_MESSAGE,
                req);
    }

    /**
     * A parameter or path segment that cannot be converted to the type the endpoint expects — a
     * UUID that is not one, a number that is text.
     *
     * <p>Unlike most of Spring's web exceptions this one does not implement {@code ErrorResponse},
     * so it fell through to the catch-all and a mistyped link was reported as a server failure. The
     * value is echoed so the person can see what was wrong, cut short so a pasted blob does not
     * travel back whole.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex, HttpServletRequest req) {
        return build(
                HttpStatus.BAD_REQUEST,
                "Bad Request",
                TYPE_MISMATCH_MESSAGE.formatted(echoed(ex.getValue()), ex.getName()),
                req);
    }

    private static String echoed(Object value) {
        String text = String.valueOf(value);
        return text.length() <= MAX_ECHOED_VALUE ? text : text.substring(0, MAX_ECHOED_VALUE) + "…";
    }

    /**
     * What a person reads for a failure Spring already classified. The reason phrase stays in
     * {@code error} for whoever reads the body as a machine; {@code message} is what the web shows.
     */
    private static String messageFor(Exception ex, HttpStatus status) {
        if (ex instanceof MissingServletRequestParameterException missing) {
            return MISSING_PARAMETER_MESSAGE.formatted(missing.getParameterName());
        }
        return switch (status) {
            case NOT_FOUND -> ROUTE_NOT_FOUND_MESSAGE;
            case METHOD_NOT_ALLOWED, UNSUPPORTED_MEDIA_TYPE, NOT_ACCEPTABLE ->
                    METHOD_NOT_ALLOWED_MESSAGE;
            case BAD_REQUEST -> BAD_REQUEST_MESSAGE;
            case SERVICE_UNAVAILABLE -> TIMEOUT_MESSAGE;
            default -> status.is5xxServerError() ? SERVER_ERROR_MESSAGE : CLIENT_ERROR_MESSAGE;
        };
    }

    /**
     * The only place a server failure's cause survives.
     *
     * <p>What the caller gets back names the status and nothing more, on purpose — the internals
     * are not theirs to see. So without this line an unexpected failure leaves no stacktrace
     * anywhere and no way to tell which request caused it.
     *
     * <p>Client errors are deliberately not logged here: they are answered with the status they
     * deserve, and recording them at ERROR would bury the failures worth reading under other
     * people's typos. The URI is taken without its query string, which is also what keeps a reset
     * token out of the log.
     */
    private static void logTheFailure(Exception ex, HttpServletRequest req) {
        log.error("Unhandled exception on {} {}", req.getMethod(), req.getRequestURI(), ex);
    }

    private ResponseEntity<ErrorResponse> build(
            HttpStatus status, String error, String message, HttpServletRequest req) {
        return ResponseEntity.status(status)
                .body(
                        ErrorResponse.of(
                                status.value(),
                                error,
                                includeMessage ? message : null,
                                req.getRequestURI()));
    }
}
