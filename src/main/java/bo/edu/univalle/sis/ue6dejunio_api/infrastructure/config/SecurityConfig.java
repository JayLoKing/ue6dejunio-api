package bo.edu.univalle.sis.ue6dejunio_api.infrastructure.config;

import bo.edu.univalle.sis.ue6dejunio_api.infrastructure.ratelimit.ClientIpResolver;
import bo.edu.univalle.sis.ue6dejunio_api.infrastructure.ratelimit.RateLimitProperties;
import bo.edu.univalle.sis.ue6dejunio_api.infrastructure.ratelimit.RateLimitStore;
import bo.edu.univalle.sis.ue6dejunio_api.infrastructure.ratelimit.RateLimitingFilter;
import bo.edu.univalle.sis.ue6dejunio_api.infrastructure.security.JwtAuthConverter;
import bo.edu.univalle.sis.ue6dejunio_api.infrastructure.web.error.SecurityErrorResponder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfigurationSource;
import tools.jackson.databind.json.JsonMapper;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private static final String[] PUBLIC_PATHS = {
        "/api/auth/login",
        "/api/auth/forgot-password",
        "/api/auth/reset-password",
        "/v3/api-docs/**",
        "/swagger-ui/**",
        "/swagger-ui.html",
        "/actuator/health"
    };

    @Bean
    public SecurityFilterChain filterChain(
            HttpSecurity http,
            JwtAuthConverter jwtAuthConverter,
            RateLimitingFilter rateLimitingFilter,
            SecurityErrorResponder securityErrorResponder,
            @Qualifier("corsConfigurationSource") CorsConfigurationSource corsSource)
            throws Exception {
        http.cors(c -> c.configurationSource(corsSource))
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(rateLimitingFilter, UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(
                        auth ->
                                auth.requestMatchers(HttpMethod.OPTIONS, "/**")
                                        .permitAll()
                                        .requestMatchers(PUBLIC_PATHS)
                                        .permitAll()
                                        .requestMatchers("/api/users/**")
                                        .hasRole("Director")
                                        // The secretariat is a school-wide READ actor. Every rule
                                        // that includes it below is
                                        // GET-only and precedes the broader rule for the same path,
                                        // except the course-lifecycle writes stated further down
                                        // (create, edit, deactivate, one homeroom teacher, copy a
                                        // year's structure). These rules only decide which roles
                                        // reach the handler;
                                        // row-level scope is enforced by @PreAuthorize on each
                                        // read.
                                        // The listing and nothing under it. It is the school's
                                        // map — which grades exist and how many parallels
                                        // each one has open — and the secretariat already reads
                                        // every student in the building by name and RUDE, which
                                        // is the more sensitive of the two. Exact path, not
                                        // "/api/courses/**": the overview behind it carries the
                                        // roster and the subjects with their teachers, and that
                                        // is the course opened rather than the course named.
                                        //
                                        // No Teacher here, deliberately. A teacher's world is the
                                        // class groups they were given, which
                                        // /api/teachers/{id}/class-groups already answers; the
                                        // whole school's course list is a question their screens
                                        // never ask.
                                        //
                                        // Unlike the rules below it, this one carries no row-level
                                        // scope behind it, and needs none: a directory of
                                        // classrooms has no row that belongs to one caller.
                                        .requestMatchers(HttpMethod.GET, "/api/courses")
                                        .hasAnyRole("Director", "Secretary")
                                        .requestMatchers(
                                                HttpMethod.GET, "/api/courses/*/attendance-stats")
                                        .hasAnyRole("Director", "Teacher", "Secretary")
                                        // RF 37 names Director and Secretario. Stated before the
                                        // Director-only rule below for the same reason the risk
                                        // panel is: swallowed by it, the @PreAuthorize that decides
                                        // which course each of them may read would never run.
                                        .requestMatchers(
                                                HttpMethod.GET,
                                                "/api/courses/*/attendance-by-student")
                                        .hasAnyRole("Director", "Teacher", "Secretary")
                                        // The secretariat's "ver curso": the same consolidated view
                                        // the Director reads, and the screen its student directory
                                        // links into. Read-only —
                                        // withdrawing a student stays the Director's alone, and it
                                        // is a different route.
                                        .requestMatchers(HttpMethod.GET, "/api/courses/*/overview")
                                        .hasAnyRole("Director", "Teacher", "Secretary")
                                        // Stated before the Director-only rule below, which would
                                        // otherwise swallow it: a
                                        // course risk panel a teacher cannot open is a panel
                                        // written for nobody, and the
                                        // @PreAuthorize behind it would never run to say so.
                                        .requestMatchers(HttpMethod.GET, "/api/courses/*/risk")
                                        .hasAnyRole("Director", "Teacher", "Secretary")
                                        // The course lifecycle is shared with the secretariat:
                                        // create with its subjects and teachers (RF 31), edit
                                        // and reassign ONE course's homeroom teacher (RF 32),
                                        // deactivate (RF 33), and copy a year's structure into
                                        // the next (RF 44), which starts by creating the year
                                        // (POST /api/academic-years, exact: activate, close and
                                        // reopen are other paths and stay the Director's).
                                        // Exact matchers, stated before the Director-only
                                        // catch-all below; swapping homeroom teachers between
                                        // courses (RF 49) and reassigning a class group's
                                        // teacher (RF 50) stay behind it.
                                        .requestMatchers(HttpMethod.POST, "/api/academic-years")
                                        .hasAnyRole("Director", "Secretary")
                                        .requestMatchers(HttpMethod.POST, "/api/courses")
                                        .hasAnyRole("Director", "Secretary")
                                        .requestMatchers(HttpMethod.PUT, "/api/courses/*")
                                        .hasAnyRole("Director", "Secretary")
                                        .requestMatchers(HttpMethod.DELETE, "/api/courses/*")
                                        .hasAnyRole("Director", "Secretary")
                                        .requestMatchers(
                                                HttpMethod.PUT, "/api/courses/*/homeroom-teacher")
                                        .hasAnyRole("Director", "Secretary")
                                        .requestMatchers(
                                                HttpMethod.POST,
                                                "/api/academic-years/*/duplicate-structure")
                                        .hasAnyRole("Director", "Secretary")
                                        .requestMatchers("/api/courses/**")
                                        .hasRole("Director")
                                        .requestMatchers("/api/levels/**")
                                        .hasRole("Director")
                                        .requestMatchers("/api/grades/**")
                                        .hasRole("Director")
                                        .requestMatchers("/api/subjects/**")
                                        .hasRole("Director")
                                        // The catalogue that groups the subjects. Administered
                                        // where they are, by whoever
                                        // administers them.
                                        .requestMatchers("/api/knowledge-areas/**")
                                        .hasRole("Director")
                                        .requestMatchers("/api/parallels/**")
                                        .hasRole("Director")
                                        .requestMatchers("/api/academic-years/**")
                                        .hasRole("Director")
                                        .requestMatchers("/api/trimester-periods/**")
                                        .hasRole("Director")
                                        .requestMatchers("/api/catalog/**")
                                        .authenticated()
                                        // The heading of every printed document: names the school,
                                        // not anybody's data.
                                        .requestMatchers(HttpMethod.GET, "/api/institution")
                                        .authenticated()
                                        .requestMatchers("/api/notifications/**")
                                        .authenticated()
                                        .requestMatchers(
                                                HttpMethod.GET, "/api/course-enrollments/**")
                                        .hasAnyRole("Director", "Teacher", "Secretary")
                                        .requestMatchers("/api/course-enrollments/**")
                                        .hasAnyRole("Director", "Teacher")
                                        .requestMatchers(HttpMethod.GET, "/api/students/**")
                                        .hasAnyRole("Director", "Teacher", "Secretary")
                                        // Taking a student off the roll is the Director's alone.
                                        // Stated here as well as on
                                        // the handler because this is where the route's reach is
                                        // read from: leaving it
                                        // inside the broader Teacher rule below made the narrower
                                        // rule easy to miss, and a
                                        // teacher could end a student's enrolments from their own
                                        // course screen.
                                        .requestMatchers(
                                                HttpMethod.POST, "/api/students/*/withdraw")
                                        .hasRole("Director")
                                        // The way back from that withdrawal is the Director's too.
                                        .requestMatchers(
                                                HttpMethod.POST, "/api/students/*/reinstate")
                                        .hasRole("Director")
                                        .requestMatchers("/api/students/**")
                                        .hasAnyRole("Director", "Teacher")
                                        .requestMatchers("/api/criteria/**")
                                        .hasAnyRole("Director", "Teacher")
                                        .requestMatchers(HttpMethod.GET, "/api/scores/**")
                                        .hasAnyRole("Director", "Teacher", "Secretary")
                                        .requestMatchers("/api/scores/**")
                                        .hasAnyRole("Director", "Teacher")
                                        .requestMatchers("/api/assessment-events/**")
                                        .hasAnyRole("Director", "Teacher")
                                        .requestMatchers("/api/assessment-scores/**")
                                        .hasAnyRole("Director", "Teacher")
                                        .requestMatchers("/api/adaptations/**")
                                        .hasAnyRole("Director", "Teacher")
                                        .requestMatchers(HttpMethod.GET, "/api/attendance/**")
                                        .hasAnyRole("Director", "Teacher", "Secretary")
                                        .requestMatchers("/api/attendance/**")
                                        .hasAnyRole("Director", "Teacher")
                                        .requestMatchers("/api/teachers/**")
                                        .hasAnyRole("Director", "Teacher")
                                        .requestMatchers(HttpMethod.GET, "/api/gradebook/**")
                                        .hasAnyRole("Director", "Teacher", "Secretary")
                                        .requestMatchers("/api/gradebook/**")
                                        .hasAnyRole("Director", "Teacher")
                                        .requestMatchers("/api/pdc/**")
                                        .hasAnyRole("Director", "Teacher")
                                        // Academic risk. Declared here like every other route
                                        // rather than left to
                                        // anyRequest(), because this is where a route's reach is
                                        // read from: running the
                                        // model over the whole school is the Director's, a
                                        // subject's own panel and rerun
                                        // belong to whoever teaches it, and the secretariat reads
                                        // without writing.
                                        .requestMatchers(HttpMethod.GET, "/api/risk/institution")
                                        .hasAnyRole("Director", "Secretary")
                                        .requestMatchers("/api/risk/**")
                                        .hasRole("Director")
                                        .requestMatchers(HttpMethod.GET, "/api/class-groups/*/risk")
                                        .hasAnyRole("Director", "Teacher", "Secretary")
                                        .requestMatchers("/api/class-groups/*/risk/**")
                                        .hasAnyRole("Director", "Teacher")
                                        .requestMatchers("/api/risk-predictions/**")
                                        .hasAnyRole("Director", "Teacher")
                                        .anyRequest()
                                        .authenticated())
                // Both places, because they catch different rejections: the resource server's own
                // entry point answers a token it could not verify, exceptionHandling answers a
                // request that arrived with none or whose role a rule above refused.
                .oauth2ResourceServer(
                        o ->
                                o.jwt(j -> j.jwtAuthenticationConverter(jwtAuthConverter))
                                        .authenticationEntryPoint(securityErrorResponder)
                                        .accessDeniedHandler(securityErrorResponder))
                .exceptionHandling(
                        e ->
                                e.authenticationEntryPoint(securityErrorResponder)
                                        .accessDeniedHandler(securityErrorResponder));
        return http.build();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration cfg)
            throws Exception {
        return cfg.getAuthenticationManager();
    }

    /** The JSON body for the 401 and 403 the chain decides before any controller runs. */
    @Bean
    public SecurityErrorResponder securityErrorResponder(JsonMapper json) {
        return new SecurityErrorResponder(json);
    }

    @Bean
    public RateLimitingFilter rateLimitingFilter(
            RateLimitProperties properties,
            ClientIpResolver ipResolver,
            RateLimitStore store,
            JwtDecoder jwtDecoder) {
        return new RateLimitingFilter(properties, ipResolver, store, jwtDecoder);
    }

    /**
     * {@link RateLimitingFilter} is already wired into the security chain via {@link #filterChain}.
     * Disabling its servlet-container auto-registration prevents Spring Boot from also registering
     * it as a plain servlet {@code Filter} bean, which would otherwise run it a second time per
     * request.
     */
    @Bean
    public FilterRegistrationBean<RateLimitingFilter> rateLimitingFilterRegistration(
            RateLimitingFilter rateLimitingFilter) {
        FilterRegistrationBean<RateLimitingFilter> registration =
                new FilterRegistrationBean<>(rateLimitingFilter);
        registration.setEnabled(false);
        return registration;
    }
}
