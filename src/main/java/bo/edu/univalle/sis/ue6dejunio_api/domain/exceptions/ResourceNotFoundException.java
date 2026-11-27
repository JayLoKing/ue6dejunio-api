package bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions;

import java.util.Map;

/**
 * Something the caller asked for by id is not there.
 *
 * <p>The message reaches a person through the web's error toast, so it names what was missing the
 * way the school calls it, with its article and agreement, and says what to do next. Call sites
 * pass whatever name they had at hand — the English class name in most places, a Spanish label in a
 * few — and both are read here, so the wording lives in one place instead of at every throw.
 *
 * <p>The id is accepted and deliberately left out of the message: a UUID tells a teacher nothing,
 * and echoing it back maps the database for anyone else. A name with no entry falls back to "el
 * registro" rather than leaking an English identifier.
 */
public class ResourceNotFoundException extends DomainException {

    private static final String FALLBACK = "el registro solicitado";

    private static final Map<String, String> PHRASES =
            Map.ofEntries(
                    Map.entry("Course", "el curso solicitado"),
                    Map.entry("Curso", "el curso solicitado"),
                    Map.entry("ClassGroup", "la materia del curso solicitada"),
                    Map.entry("Materia del curso", "la materia del curso solicitada"),
                    Map.entry("Subject", "la materia solicitada"),
                    Map.entry("Materia", "la materia solicitada"),
                    Map.entry("AcademicYear", "la gestión solicitada"),
                    Map.entry("Level", "el nivel solicitado"),
                    Map.entry("KnowledgeArea", "el área de conocimiento solicitada"),
                    Map.entry("Criterion", "el criterio solicitado"),
                    Map.entry("CourseEnrollment", "la inscripción solicitada"),
                    Map.entry("AssessmentEvent", "la actividad solicitada"),
                    Map.entry("AssessmentScore", "la nota solicitada"),
                    Map.entry("AcademicScore", "la nota solicitada"),
                    Map.entry("TrimesterPeriod", "el trimestre solicitado"),
                    Map.entry("Grade", "el grado solicitado"),
                    Map.entry("Grado", "el grado solicitado"),
                    Map.entry("Parallel", "el paralelo solicitado"),
                    Map.entry("Paralelo", "el paralelo solicitado"),
                    Map.entry("CurriculumPlan", "el PDC solicitado"),
                    Map.entry("PDC", "el PDC solicitado"),
                    Map.entry(
                            "Bloque de materia del PDC", "el bloque de materia del PDC solicitado"),
                    Map.entry("Student", "el estudiante solicitado"),
                    Map.entry("Estudiante", "el estudiante solicitado"),
                    Map.entry("User", "el usuario solicitado"),
                    Map.entry("Usuario", "el usuario solicitado"),
                    Map.entry("Usuario receptor", "el usuario destinatario solicitado"),
                    Map.entry("Teacher", "el docente solicitado"),
                    Map.entry("Docente", "el docente solicitado"),
                    Map.entry("Rol", "el rol solicitado"),
                    Map.entry("Adaptacion", "la adaptación curricular solicitada"),
                    Map.entry("Notificacion", "la notificación solicitada"),
                    Map.entry("Predicción de riesgo", "la predicción de riesgo solicitada"),
                    Map.entry(
                            "Cambio de Director en curso",
                            "el cambio de Director del curso solicitado"));

    public ResourceNotFoundException(String resource, Object id) {
        super(
                "No se encontró %s. Puede que se haya eliminado; actualiza la página e intenta de nuevo."
                        .formatted(PHRASES.getOrDefault(resource, FALLBACK)));
    }
}
