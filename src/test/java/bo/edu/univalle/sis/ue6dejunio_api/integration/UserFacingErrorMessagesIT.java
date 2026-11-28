package bo.edu.univalle.sis.ue6dejunio_api.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The failures Spring itself classifies — an unknown route, a missing or malformed parameter, a
 * wrong method, an unreadable body — reach a person through the web's error toast, so their {@code
 * message} has to be Spanish and say what to do next. The status code stays the one Spring chose;
 * only the words change.
 */
class UserFacingErrorMessagesIT extends AbstractIntegrationTest {

    @Autowired private MockMvc mvc;

    private String director;

    @BeforeEach
    void signIn() {
        director = "Bearer " + tokenFor(seedUser("Director", false), "Director");
    }

    @Test
    void anUnknownRoute_is404_inSpanish() throws Exception {
        mvc.perform(get("/api/does-not-exist").header("Authorization", director))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "La dirección solicitada no existe. Revisa el enlace o"
                                                + " vuelve al inicio."));
    }

    @Test
    void aMissingParameter_is400_andNamesTheParameter() throws Exception {
        mvc.perform(get("/api/assessment-scores").header("Authorization", director))
                .andExpect(status().isBadRequest())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "Falta el dato «id_course_enrollment» en la solicitud."
                                                + " Actualiza la página e intenta de nuevo."));
    }

    /** A malformed UUID used to fall through to the catch-all and come back as a server failure. */
    @Test
    void aMalformedParameter_is400_notAServerFailure() throws Exception {
        mvc.perform(
                        get("/api/assessment-scores")
                                .param("id_course_enrollment", "abc")
                                .header("Authorization", director))
                .andExpect(status().isBadRequest())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "El valor «abc» no es válido para «id_course_enrollment»."
                                                + " Actualiza la página e intenta de nuevo."));
    }

    @Test
    void aWrongMethod_is405_inSpanish() throws Exception {
        mvc.perform(put("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "La operación no está permitida de esta forma. Actualiza"
                                                + " la página e intenta de nuevo."));
    }

    @Test
    void anUnreadableBody_is400_inSpanish() throws Exception {
        mvc.perform(
                        post("/api/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "Los datos enviados no tienen el formato esperado. Revisa"
                                                + " el formulario e intenta de nuevo."));
    }

    @Test
    void anInvalidBody_is400_withTheSummaryInSpanish() throws Exception {
        mvc.perform(
                        post("/api/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"email\":\"\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(
                        jsonPath("$.message")
                                .value(
                                        "Hay datos inválidos en el formulario. Revisa los campos"
                                                + " marcados e intenta de nuevo."))
                .andExpect(jsonPath("$.details").isArray());
    }

    /** No password can contain whitespace, so the login refuses one before looking anyone up. */
    @Test
    void aLoginPasswordWithASpace_is400_withItsOwnMessage() throws Exception {
        mvc.perform(
                        post("/api/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"email\":\"someone@ue6.test\","
                                                + "\"password\":\"Secreta 123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0].field").value("password"))
                .andExpect(
                        jsonPath("$.details[0].message")
                                .value("La contraseña no puede tener espacios."));
    }

    /** A login password shorter than any the system ever issued is refused in Spanish. */
    @Test
    void aShortLoginPassword_is400_inSpanish() throws Exception {
        mvc.perform(
                        post("/api/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"email\":\"someone@ue6.test\",\"password\":\"abc\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(
                        jsonPath("$.details[0].message")
                                .value("La contraseña debe tener entre 6 y 100 caracteres."));
    }

    /**
     * The change-password door holds the new password to the policy, so a space in it is refused
     * before the current password is even checked.
     */
    @Test
    void aNewPasswordWithASpace_is400() throws Exception {
        java.util.UUID me = seedUser("Teacher", false);

        mvc.perform(
                        post("/api/auth/change-password")
                                .header("Authorization", "Bearer " + tokenFor(me, "Teacher"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"currentPassword\":\"pwd\","
                                                + "\"newPassword\":\"Nueva Clave1!\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0].field").value("newPassword"))
                .andExpect(
                        jsonPath("$.details[0].message")
                                .value(
                                        "La contraseña debe tener al menos 8 caracteres, sin"
                                                + " espacios, con una mayúscula, una minúscula, un"
                                                + " número y un carácter especial."));
    }

    /**
     * A browser set to English must not turn the per-field messages English: the school reads
     * Spanish whatever the machine's language, and Hibernate Validator ships an English bundle that
     * would answer for {@code Accept-Language: en} if nothing outranked it.
     */
    @Test
    void fieldMessages_staySpanish_forAnEnglishBrowser() throws Exception {
        mvc.perform(
                        post("/api/auth/login")
                                .header("Accept-Language", "en")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"email\":\"not-an-email\",\"password\":\"Secreta123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0].field").value("email"))
                .andExpect(
                        jsonPath("$.details[0].message")
                                .value("Ingresa un correo electrónico válido."));
    }
}
