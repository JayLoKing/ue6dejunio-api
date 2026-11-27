package bo.edu.univalle.sis.ue6dejunio_api.infrastructure.ratelimit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Enforces per-request throttling before authentication runs. Order of checks per request:
 * endpoint-specific limiter (login / change-password / change-email / forgot / reset), then the
 * global limiter. Any rejection short-circuits with {@code 429 Too Many Requests} + {@code
 * Retry-After}, identical regardless of whether the submitted email exists, and never invokes
 * downstream authentication.
 *
 * <p>The global limiter is per verified user, falling back to per IP. Behind the web proxy, or a
 * school behind one NAT address, every member of staff arrives from the same IP, so a per-IP budget
 * is shared by the whole school and throttles normal work. The user is taken only from a bearer
 * token the app's {@link JwtDecoder} verifies (signature and expiry): an unverified subject would
 * let anyone mint fresh buckets with made-up tokens and bypass the limit, so a missing, forged,
 * expired or otherwise undecodable token is limited by IP, together with anonymous traffic.
 *
 * <p>Deliberately NOT a {@code @Component}: {@link OncePerRequestFilter} implements {@code
 * jakarta.servlet.Filter}, and {@code @WebMvcTest} slices auto-register any {@code Filter}-typed
 * {@code @Component} bean found anywhere on the classpath, which would break every unrelated
 * {@code @WebMvcTest} that does not also provide this filter's dependencies. It is instead wired
 * explicitly as a {@code @Bean} in {@link
 * bo.edu.univalle.sis.ue6dejunio_api.infrastructure.config.SecurityConfig}.
 */
public class RateLimitingFilter extends OncePerRequestFilter {

    private static final Logger LOG = LoggerFactory.getLogger(RateLimitingFilter.class);

    private static final String LOGIN_PATH = "/api/auth/login";
    private static final String CHANGE_PASSWORD_PATH = "/api/auth/change-password";
    private static final String CHANGE_EMAIL_PATH = "/api/auth/change-email";
    private static final String FORGOT_PASSWORD_PATH = "/api/auth/forgot-password";
    private static final String RESET_PASSWORD_PATH = "/api/auth/reset-password";
    private static final String UNKNOWN_SUBJECT = "unknown";
    // Shown to the user as is by the web, so it is Spanish and says what to do. Kept ASCII on
    // purpose: the body never depends on how a client decodes it.
    private static final String TOO_MANY_REQUESTS_BODY =
            "{\"message\":\"Hiciste demasiadas solicitudes seguidas. "
                    + "Espera unos segundos y vuelve a intentarlo.\"}";

    private final RateLimitProperties properties;
    private final ClientIpResolver ipResolver;
    private final RateLimitStore store;
    private final JwtDecoder jwtDecoder;
    // Deliberately NOT a Spring-managed bean: this app's Boot 4 auto-configuration wires the new
    // Jackson 3 (tools.jackson) JsonMapper for MVC, not a classic com.fasterxml ObjectMapper bean.
    // A private, lightweight instance is sufficient for this filter's own key-only JSON parsing.
    private final ObjectMapper objectMapper = new ObjectMapper();

    public RateLimitingFilter(
            RateLimitProperties properties,
            ClientIpResolver ipResolver,
            RateLimitStore store,
            JwtDecoder jwtDecoder) {
        this.properties = properties;
        this.ipResolver = ipResolver;
        this.store = store;
        this.jwtDecoder = jwtDecoder;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!properties.isEnabled()) {
            filterChain.doFilter(request, response);
            return;
        }

        String ip = resolveIpSafely(request);
        HttpServletRequest effectiveRequest = request;

        boolean isLogin = isJsonPostTo(request, LOGIN_PATH);
        boolean isChangePassword = isJsonPostTo(request, CHANGE_PASSWORD_PATH);
        boolean isChangeEmail = isJsonPostTo(request, CHANGE_EMAIL_PATH);
        boolean isForgotPassword = isJsonPostTo(request, FORGOT_PASSWORD_PATH);
        boolean isResetPassword = isJsonPostTo(request, RESET_PASSWORD_PATH);

        String specificKey = null;
        RateLimitProperties.Bucket specificConfig = null;

        if (isLogin) {
            CachedBodyHttpServletRequest cached = new CachedBodyHttpServletRequest(request);
            effectiveRequest = cached;
            specificKey = "login:" + ip + ":" + extractEmail(cached.getCachedBody());
            specificConfig = properties.getLogin();
        } else if (isChangePassword) {
            CachedBodyHttpServletRequest cached = new CachedBodyHttpServletRequest(request);
            effectiveRequest = cached;
            specificKey = "cpw:" + ip + ":" + extractUserId(request);
            specificConfig = properties.getChangePassword();
        } else if (isChangeEmail) {
            // Same shape and limits as change-password: both take the current password, so both are
            // a way to guess it. Its own key, so spending one form's attempts does not lock the
            // other.
            specificKey = "cem:" + ip + ":" + extractUserId(request);
            specificConfig = properties.getChangePassword();
        } else if (isForgotPassword) {
            CachedBodyHttpServletRequest cached = new CachedBodyHttpServletRequest(request);
            effectiveRequest = cached;
            specificKey = "fpw:" + ip + ":" + extractEmail(cached.getCachedBody());
            specificConfig = properties.getForgotPassword();
        } else if (isResetPassword) {
            specificKey = "rpw:" + ip;
            specificConfig = properties.getResetPassword();
        }

        if (specificKey != null) {
            ConsumptionProbe probe = tryConsume(specificKey, specificConfig);
            if (!probe.isConsumed()) {
                writeTooManyRequests(response, probe);
                return;
            }
        }

        ConsumptionProbe globalProbe = tryConsume(globalKey(request, ip), properties.getGlobal());
        if (!globalProbe.isConsumed()) {
            writeTooManyRequests(response, globalProbe);
            return;
        }

        filterChain.doFilter(effectiveRequest, response);
    }

    private String resolveIpSafely(HttpServletRequest request) {
        try {
            String ip = ipResolver.resolve(request);
            return (ip == null || ip.isBlank()) ? ClientIpResolver.UNKNOWN_IP : ip;
        } catch (RuntimeException ex) {
            LOG.warn(
                    "Client IP resolution failed, falling back to '{}'",
                    ClientIpResolver.UNKNOWN_IP,
                    ex);
            return ClientIpResolver.UNKNOWN_IP;
        }
    }

    private boolean isJsonPostTo(HttpServletRequest request, String path) {
        return "POST".equalsIgnoreCase(request.getMethod())
                && path.equals(request.getRequestURI())
                && isJsonContentType(request.getContentType());
    }

    private boolean isJsonContentType(String contentType) {
        return contentType != null
                && contentType.toLowerCase(Locale.ROOT).contains(MediaType.APPLICATION_JSON_VALUE);
    }

    private String extractEmail(byte[] body) {
        try {
            JsonNode node = objectMapper.readTree(body);
            String email = node.path("email").asText(null);
            return (email == null || email.isBlank())
                    ? UNKNOWN_SUBJECT
                    : email.trim().toLowerCase(Locale.ROOT);
        } catch (Exception ex) {
            return UNKNOWN_SUBJECT;
        }
    }

    /**
     * Extracts the JWT subject from the {@code Authorization} header WITHOUT verifying the
     * signature — used only as a rate-limiting key before real authentication runs. Any parsing
     * failure falls back to {@link #UNKNOWN_SUBJECT} rather than throwing.
     */
    private String extractUserId(HttpServletRequest request) {
        try {
            String header = request.getHeader(HttpHeaders.AUTHORIZATION);
            if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
                return UNKNOWN_SUBJECT;
            }
            String[] parts = header.substring(7).trim().split("\\.");
            if (parts.length < 2) {
                return UNKNOWN_SUBJECT;
            }
            byte[] payload = Base64.getUrlDecoder().decode(parts[1]);
            JsonNode node = objectMapper.readTree(payload);
            String subject = node.path("sub").asText(null);
            return (subject == null || subject.isBlank()) ? UNKNOWN_SUBJECT : subject;
        } catch (Exception ex) {
            return UNKNOWN_SUBJECT;
        }
    }

    /**
     * Global bucket key: {@code global:user:<sub>} when the bearer token passes the app's {@link
     * JwtDecoder} (signature and expiry verified) and carries a subject; {@code global:ip:<ip>}
     * otherwise. Decodes at most once per request, and only when a Bearer header is present.
     */
    private String globalKey(HttpServletRequest request, String ip) {
        String subject = verifiedSubject(request);
        return subject != null ? "global:user:" + subject : "global:ip:" + ip;
    }

    /**
     * Returns the subject of a verified bearer token, or {@code null} when there is no token or it
     * does not verify. Unlike {@link #extractUserId}, a forged or expired token yields nothing, so
     * it cannot mint its own bucket.
     */
    private String verifiedSubject(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        String token = header.substring(7).trim();
        if (token.isEmpty()) {
            return null;
        }
        try {
            Jwt jwt = jwtDecoder.decode(token);
            String subject = jwt == null ? null : jwt.getSubject();
            return (subject == null || subject.isBlank()) ? null : subject;
        } catch (RuntimeException ex) {
            // JwtException for a bad signature, expiry or malformed token; anything else the
            // decoder throws gets the same treatment. Rate limiting must never fail the request.
            return null;
        }
    }

    private ConsumptionProbe tryConsume(String key, RateLimitProperties.Bucket config) {
        Bandwidth bandwidth =
                Bandwidth.builder()
                        .capacity(config.getCapacity())
                        .refillGreedy(config.getRefillPerMinute(), Duration.ofMinutes(1))
                        .build();
        Bucket bucket = store.resolveBucket(key, bandwidth);
        return bucket.tryConsumeAndReturnRemaining(1);
    }

    private void writeTooManyRequests(HttpServletResponse response, ConsumptionProbe probe)
            throws IOException {
        long retryAfterSeconds =
                Math.max(1, Duration.ofNanos(probe.getNanosToWaitForRefill()).toSeconds() + 1);
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(TOO_MANY_REQUESTS_BODY);
        response.getWriter().flush();
    }
}
