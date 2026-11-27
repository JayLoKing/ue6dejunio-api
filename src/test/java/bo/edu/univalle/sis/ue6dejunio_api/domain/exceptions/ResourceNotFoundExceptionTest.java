package bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The 404 a person reads names what was missing in Spanish, with the right article, and tells them
 * what to do — whatever name the call site happened to pass, English class name or Spanish label.
 */
class ResourceNotFoundExceptionTest {

    private static final String TAIL =
            " Puede que se haya eliminado; actualiza la página e intenta de nuevo.";

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "Course | el curso solicitado",
                "Curso | el curso solicitado",
                "ClassGroup | la materia del curso solicitada",
                "Materia del curso | la materia del curso solicitada",
                "Subject | la materia solicitada",
                "Materia | la materia solicitada",
                "AcademicYear | la gestión solicitada",
                "Level | el nivel solicitado",
                "KnowledgeArea | el área de conocimiento solicitada",
                "Criterion | el criterio solicitado",
                "CourseEnrollment | la inscripción solicitada",
                "AssessmentEvent | la actividad solicitada",
                "AssessmentScore | la nota solicitada",
                "AcademicScore | la nota solicitada",
                "TrimesterPeriod | el trimestre solicitado",
                "Grade | el grado solicitado",
                "Grado | el grado solicitado",
                "Parallel | el paralelo solicitado",
                "Paralelo | el paralelo solicitado",
                "CurriculumPlan | el PDC solicitado",
                "PDC | el PDC solicitado",
                "Bloque de materia del PDC | el bloque de materia del PDC solicitado",
                "Estudiante | el estudiante solicitado",
                "Student | el estudiante solicitado",
                "Usuario | el usuario solicitado",
                "User | el usuario solicitado",
                "Usuario receptor | el usuario destinatario solicitado",
                "Docente | el docente solicitado",
                "Rol | el rol solicitado",
                "Adaptacion | la adaptación curricular solicitada",
                "Notificacion | la notificación solicitada",
                "Predicción de riesgo | la predicción de riesgo solicitada",
                "Cambio de Director en curso | el cambio de Director del curso solicitado",
            })
    void aKnownName_readsAsASpanishNounWithItsArticle(String resource, String phrase) {
        assertThat(new ResourceNotFoundException(resource, UUID.randomUUID()).getMessage())
                .isEqualTo("No se encontró " + phrase + "." + TAIL);
    }

    @Test
    void anUnknownName_fallsBackToAGenericRecord() {
        assertThat(new ResourceNotFoundException("SomethingNew", 7).getMessage())
                .isEqualTo("No se encontró el registro solicitado." + TAIL);
    }

    /** An id means nothing to a teacher and maps the database for anyone else. */
    @Test
    void theIdNeverReachesTheMessage() {
        UUID id = UUID.randomUUID();

        assertThat(new ResourceNotFoundException("Course", id).getMessage())
                .doesNotContain(id.toString());
    }
}
