package bo.edu.univalle.sis.ue6dejunio_api.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

class CorsConfigTest {

    private final UrlBasedCorsConfigurationSource source =
            new CorsConfig().corsConfigurationSource("http://localhost:5173");

    private CorsConfiguration configFor(String path) {
        return source.getCorsConfiguration(new MockHttpServletRequest("GET", path));
    }

    /**
     * A browser hides every response header CORS does not expose, so without this the web could not
     * read how long a 429 asks it to wait.
     */
    @Test
    void exposesRetryAfter_soTheBrowserCanReadItOnA429() {
        assertThat(configFor("/api/assessment-scores/sheet").getExposedHeaders())
                .contains("Retry-After");
    }

    @Test
    void keepsExposingTheHeadersItAlreadyDid() {
        assertThat(configFor("/api/auth/login").getExposedHeaders())
                .contains("Authorization", "Location");
    }
}
