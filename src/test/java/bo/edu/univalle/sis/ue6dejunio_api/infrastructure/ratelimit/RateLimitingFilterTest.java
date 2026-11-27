package bo.edu.univalle.sis.ue6dejunio_api.infrastructure.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * Pure unit tests for {@link RateLimitingFilter}: no Spring context, no DB, no Docker — drives the
 * filter directly with {@link MockHttpServletRequest}/{@link MockHttpServletResponse}. Covers the
 * spec's throttling, enumeration-safety, filter-ordering, and fail-safe requirements.
 */
class RateLimitingFilterTest {

    private static final String FIXED_IP = "203.0.113.10";

    private RateLimitProperties properties;
    private InMemoryBucketStore store;
    private JwtDecoder jwtDecoder;

    @BeforeEach
    void setUp() {
        jwtDecoder = mock(JwtDecoder.class);
        properties = new RateLimitProperties();
        properties.setEnabled(true);
        properties.getLogin().setCapacity(5);
        properties.getLogin().setRefillPerMinute(5);
        properties.getGlobal().setCapacity(100);
        properties.getGlobal().setRefillPerMinute(100);
        properties.getChangePassword().setCapacity(5);
        properties.getChangePassword().setRefillPerMinute(5);
        store = new InMemoryBucketStore();
    }

    private RateLimitingFilter filter(ClientIpResolver ipResolver) {
        return new RateLimitingFilter(properties, ipResolver, store, jwtDecoder);
    }

    /** Teaches the mocked decoder to accept {@code token} as a verified JWT for {@code subject}. */
    private void acceptToken(String token, String subject) {
        Jwt jwt =
                Jwt.withTokenValue(token)
                        .header("alg", "RS256")
                        .subject(subject)
                        .issuedAt(Instant.now())
                        .expiresAt(Instant.now().plusSeconds(600))
                        .build();
        when(jwtDecoder.decode(token)).thenReturn(jwt);
    }

    private static MockHttpServletRequest apiRequest(String bearerToken) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/courses");
        if (bearerToken != null) {
            request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken);
        }
        return request;
    }

    /** Sends {@code times} requests and returns the status of the last one. */
    private static int sendTimes(
            RateLimitingFilter filter, MockHttpServletRequest request, int times) throws Exception {
        int status = 0;
        for (int i = 0; i < times; i++) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(request, response, countingChain(new AtomicInteger()));
            status = response.getStatus();
        }
        return status;
    }

    private static ClientIpResolver fixedIp(String ip) {
        return request -> ip;
    }

    private static MockHttpServletRequest loginRequest(String email) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.setContentType(MediaType.APPLICATION_JSON_VALUE);
        request.setContent(
                ("{\"email\":\"" + email + "\",\"password\":\"secret123\"}")
                        .getBytes(StandardCharsets.UTF_8));
        return request;
    }

    private static MockHttpServletRequest changePasswordRequest(String subject) {
        MockHttpServletRequest request =
                new MockHttpServletRequest("POST", "/api/auth/change-password");
        request.setContentType(MediaType.APPLICATION_JSON_VALUE);
        request.setContent(
                "{\"currentPassword\":\"old12345\",\"newPassword\":\"new12345\"}"
                        .getBytes(StandardCharsets.UTF_8));
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + fakeJwt(subject));
        return request;
    }

    /**
     * Builds a syntactically valid (but unsigned) JWT. The endpoint-specific keys read its subject
     * without verifying it; the global limiter does not accept it (the mocked decoder returns
     * nothing for it), so it falls back to the IP bucket.
     */
    private static String fakeJwt(String subject) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String header =
                encoder.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
        String payload =
                encoder.encodeToString(
                        ("{\"sub\":\"" + subject + "\"}").getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + ".";
    }

    private static FilterChain countingChain(AtomicInteger counter) {
        return (req, res) -> counter.incrementAndGet();
    }

    @Test
    void sixthLoginAttempt_sameIpAndEmail_returns429WithRetryAfter() throws Exception {
        AtomicInteger downstreamInvocations = new AtomicInteger();
        RateLimitingFilter filter = filter(fixedIp(FIXED_IP));
        FilterChain chain = countingChain(downstreamInvocations);

        for (int i = 1; i <= 5; i++) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(loginRequest("user@example.com"), response, chain);
            assertThat(response.getStatus()).isEqualTo(200); // untouched by filter -> passed
        }
        assertThat(downstreamInvocations.get()).isEqualTo(5);

        MockHttpServletResponse sixthResponse = new MockHttpServletResponse();
        filter.doFilter(loginRequest("user@example.com"), sixthResponse, chain);

        assertThat(sixthResponse.getStatus()).isEqualTo(429);
        assertThat(sixthResponse.getHeader(HttpHeaders.RETRY_AFTER)).isNotNull();
        // Rejected request must never reach downstream (AuthService is never invoked).
        assertThat(downstreamInvocations.get()).isEqualTo(5);
    }

    @Test
    void enumerationSafe_existingAndNonExistingEmail_identical429() throws Exception {
        RateLimitingFilter filter = filter(fixedIp(FIXED_IP));
        FilterChain chain = countingChain(new AtomicInteger());

        // Exhaust the key for the existing email.
        for (int i = 0; i < 5; i++) {
            filter.doFilter(
                    loginRequest("existing@example.com"), new MockHttpServletResponse(), chain);
        }
        MockHttpServletResponse existingResponse = new MockHttpServletResponse();
        filter.doFilter(loginRequest("existing@example.com"), existingResponse, chain);

        // A brand-new key for a non-existing email, exhausted the same way.
        for (int i = 0; i < 5; i++) {
            filter.doFilter(
                    loginRequest("nonexisting@example.com"), new MockHttpServletResponse(), chain);
        }
        MockHttpServletResponse nonExistingResponse = new MockHttpServletResponse();
        filter.doFilter(loginRequest("nonexisting@example.com"), nonExistingResponse, chain);

        assertThat(existingResponse.getStatus())
                .isEqualTo(nonExistingResponse.getStatus())
                .isEqualTo(429);
        assertThat(existingResponse.getContentAsString())
                .isEqualTo(nonExistingResponse.getContentAsString());
        assertThat(existingResponse.getContentType())
                .isEqualTo(nonExistingResponse.getContentType());
    }

    @Test
    void globalLimiter_exceededAcrossEndpoints_returns429() throws Exception {
        properties.getGlobal().setCapacity(3);
        properties.getGlobal().setRefillPerMinute(3);
        RateLimitingFilter filter = filter(fixedIp("198.51.100.20"));
        FilterChain chain = countingChain(new AtomicInteger());

        for (int i = 0; i < 3; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/auth/me");
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, chain);
            assertThat(res.getStatus()).isEqualTo(200);
        }

        MockHttpServletRequest fourth = new MockHttpServletRequest("GET", "/api/auth/me");
        MockHttpServletResponse fourthResponse = new MockHttpServletResponse();
        filter.doFilter(fourth, fourthResponse, chain);

        assertThat(fourthResponse.getStatus()).isEqualTo(429);
        assertThat(fourthResponse.getHeader(HttpHeaders.RETRY_AFTER)).isNotNull();
        // The web shows this message as is, so it speaks to the user and says what to do.
        assertThat(fourthResponse.getContentAsString(StandardCharsets.UTF_8))
                .isEqualTo(
                        "{\"message\":\"Hiciste demasiadas solicitudes seguidas. "
                                + "Espera unos segundos y vuelve a intentarlo.\"}");
    }

    /**
     * Behind the web proxy or a school NAT every user arrives from one address, so the global
     * budget belongs to the verified user: spending one user's budget never throttles another.
     */
    @Test
    void globalLimiter_twoVerifiedUsersFromSameIp_eachGetOwnBudget() throws Exception {
        properties.getGlobal().setCapacity(3);
        properties.getGlobal().setRefillPerMinute(3);
        acceptToken("token-a", "user-a");
        acceptToken("token-b", "user-b");
        RateLimitingFilter filter = filter(fixedIp(FIXED_IP));

        int userAFourth = sendTimes(filter, apiRequest("token-a"), 4);
        int userBFirst = sendTimes(filter, apiRequest("token-b"), 1);

        assertThat(userAFourth).isEqualTo(429);
        assertThat(userBFirst).isEqualTo(200);
        // Decoded once per request, never twice.
        verify(jwtDecoder, times(4)).decode("token-a");
        verify(jwtDecoder, times(1)).decode("token-b");
    }

    @Test
    void globalLimiter_sameVerifiedUserFromTwoIps_sharesOneBudget() throws Exception {
        properties.getGlobal().setCapacity(3);
        properties.getGlobal().setRefillPerMinute(3);
        acceptToken("token-a", "user-a");
        RateLimitingFilter filter = filter(HttpServletRequest::getRemoteAddr);
        MockHttpServletRequest fromFirstIp = apiRequest("token-a");
        fromFirstIp.setRemoteAddr("198.51.100.1");
        MockHttpServletRequest fromSecondIp = apiRequest("token-a");
        fromSecondIp.setRemoteAddr("198.51.100.2");

        sendTimes(filter, fromFirstIp, 3);
        int fromSecondIpStatus = sendTimes(filter, fromSecondIp, 1);

        assertThat(fromSecondIpStatus).isEqualTo(429);
    }

    /**
     * A token the decoder does not verify must never earn its own bucket — otherwise anyone could
     * bypass the limit by minting random subjects. It is limited by IP, together with anonymous
     * requests from that address.
     */
    @Test
    void globalLimiter_unverifiedToken_sharesIpBucketWithAnonymousRequests() throws Exception {
        properties.getGlobal().setCapacity(3);
        properties.getGlobal().setRefillPerMinute(3);
        when(jwtDecoder.decode("forged")).thenThrow(new BadJwtException("bad signature"));
        when(jwtDecoder.decode("broken")).thenThrow(new IllegalStateException("boom"));
        when(jwtDecoder.decode("no-subject"))
                .thenReturn(
                        Jwt.withTokenValue("no-subject")
                                .header("alg", "RS256")
                                .claim("scope", "x")
                                .build());
        RateLimitingFilter filter = filter(fixedIp(FIXED_IP));

        sendTimes(filter, apiRequest("forged"), 1);
        sendTimes(filter, apiRequest("broken"), 1);
        sendTimes(filter, apiRequest("no-subject"), 1);
        int anonymousStatus = sendTimes(filter, apiRequest(null), 1);
        int forgedAgainStatus = sendTimes(filter, apiRequest("forged"), 1);

        assertThat(anonymousStatus).isEqualTo(429);
        assertThat(forgedAgainStatus).isEqualTo(429);
    }

    @Test
    void globalLimiter_anonymousRequests_limitedByIp_withoutTouchingVerifiedUser()
            throws Exception {
        properties.getGlobal().setCapacity(3);
        properties.getGlobal().setRefillPerMinute(3);
        acceptToken("token-a", "user-a");
        RateLimitingFilter filter = filter(fixedIp(FIXED_IP));

        int anonymousFourth = sendTimes(filter, apiRequest(null), 4);
        int verifiedUserStatus = sendTimes(filter, apiRequest("token-a"), 1);

        assertThat(anonymousFourth).isEqualTo(429);
        assertThat(verifiedUserStatus).isEqualTo(200);
        // Requests without a Bearer header never reach the decoder.
        verify(jwtDecoder, times(1)).decode(anyString());
    }

    @Test
    void changePassword_exceededForKey_returns429() throws Exception {
        properties.getChangePassword().setCapacity(2);
        properties.getChangePassword().setRefillPerMinute(2);
        RateLimitingFilter filter = filter(fixedIp(FIXED_IP));
        FilterChain chain = countingChain(new AtomicInteger());

        for (int i = 0; i < 2; i++) {
            filter.doFilter(
                    changePasswordRequest("11111111-1111-1111-1111-111111111111"),
                    new MockHttpServletResponse(),
                    chain);
        }
        MockHttpServletResponse thirdResponse = new MockHttpServletResponse();
        filter.doFilter(
                changePasswordRequest("11111111-1111-1111-1111-111111111111"),
                thirdResponse,
                chain);

        assertThat(thirdResponse.getStatus()).isEqualTo(429);
        assertThat(thirdResponse.getHeader(HttpHeaders.RETRY_AFTER)).isNotNull();
    }

    private static MockHttpServletRequest changeEmailRequest(String subject) {
        MockHttpServletRequest request =
                new MockHttpServletRequest("POST", "/api/auth/change-email");
        request.setContentType(MediaType.APPLICATION_JSON_VALUE);
        request.setContent(
                "{\"newEmail\":\"a@ue6.bo\",\"currentPassword\":\"old12345\"}"
                        .getBytes(StandardCharsets.UTF_8));
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + fakeJwt(subject));
        return request;
    }

    /**
     * Changing the email takes the current password just like changing the password does, so it is
     * throttled the same way, per user. Its bucket is its own: spending one form's attempts does
     * not lock the other.
     */
    @Test
    void changeEmail_exceededForKey_returns429_withoutSpendingChangePassword() throws Exception {
        properties.getChangePassword().setCapacity(2);
        properties.getChangePassword().setRefillPerMinute(2);
        RateLimitingFilter filter = filter(fixedIp(FIXED_IP));
        AtomicInteger passed = new AtomicInteger();
        FilterChain chain = countingChain(passed);
        String subject = "22222222-2222-2222-2222-222222222222";

        for (int i = 0; i < 2; i++) {
            filter.doFilter(changeEmailRequest(subject), new MockHttpServletResponse(), chain);
        }
        MockHttpServletResponse thirdResponse = new MockHttpServletResponse();
        filter.doFilter(changeEmailRequest(subject), thirdResponse, chain);
        MockHttpServletResponse passwordResponse = new MockHttpServletResponse();
        filter.doFilter(changePasswordRequest(subject), passwordResponse, chain);

        assertThat(thirdResponse.getStatus()).isEqualTo(429);
        assertThat(thirdResponse.getHeader(HttpHeaders.RETRY_AFTER)).isNotNull();
        assertThat(passwordResponse.getStatus()).isNotEqualTo(429);
        assertThat(passed.get()).isEqualTo(3);
    }

    @Test
    void ipResolverThrows_filterFailsSafe_doesNotCrashRequest() throws Exception {
        ClientIpResolver throwingResolver =
                request -> {
                    throw new IllegalStateException("boom");
                };
        RateLimitingFilter filter = filter(throwingResolver);
        AtomicInteger downstreamInvocations = new AtomicInteger();
        FilterChain chain = countingChain(downstreamInvocations);

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(loginRequest("safe@example.com"), response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(downstreamInvocations.get()).isEqualTo(1);
    }

    @Test
    void underLimitLogin_bodyStillReadableDownstream_regression() throws Exception {
        RateLimitingFilter filter = filter(fixedIp(FIXED_IP));
        AtomicInteger downstreamInvocations = new AtomicInteger();
        String[] capturedBody = new String[1];
        FilterChain chain =
                (req, res) -> {
                    downstreamInvocations.incrementAndGet();
                    capturedBody[0] =
                            new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                };

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(loginRequest("director@ue6.bo"), response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(downstreamInvocations.get()).isEqualTo(1);
        assertThat(capturedBody[0]).contains("director@ue6.bo").contains("secret123");
    }

    @Test
    void disabledFeatureFlag_passesThroughWithoutLimiting() throws Exception {
        properties.setEnabled(false);
        properties.getLogin().setCapacity(1);
        properties.getLogin().setRefillPerMinute(1);
        RateLimitingFilter filter = filter(fixedIp(FIXED_IP));
        AtomicInteger downstreamInvocations = new AtomicInteger();
        FilterChain chain = countingChain(downstreamInvocations);

        for (int i = 0; i < 10; i++) {
            filter.doFilter(loginRequest("x@example.com"), new MockHttpServletResponse(), chain);
        }

        assertThat(downstreamInvocations.get()).isEqualTo(10);
    }

    @Test
    void differentEmails_sameIp_independentBuckets() throws Exception {
        RateLimitingFilter filter = filter(fixedIp(FIXED_IP));
        AtomicInteger downstreamInvocations = new AtomicInteger();
        FilterChain chain = countingChain(downstreamInvocations);

        for (int i = 0; i < 5; i++) {
            filter.doFilter(loginRequest("a@example.com"), new MockHttpServletResponse(), chain);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(loginRequest("b@example.com"), response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
    }
}
