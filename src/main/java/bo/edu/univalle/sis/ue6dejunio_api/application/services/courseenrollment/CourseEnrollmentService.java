package bo.edu.univalle.sis.ue6dejunio_api.application.services.courseenrollment;

import bo.edu.univalle.sis.ue6dejunio_api.application.services.academicyear.ClosedYearGuard;
import bo.edu.univalle.sis.ue6dejunio_api.application.services.student.StudentBirthDateRule;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.ConflictException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.exceptions.ResourceNotFoundException;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.common.PageQuery;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.common.PageResult;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.courseenrollment.CourseStudent;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.courseenrollment.EnrollConflict;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.courseenrollment.EnrollResult;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.courseenrollment.EnrollToCourseCommand;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.courseenrollment.EnrolledElsewhere;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.courseenrollment.ReinstatedStudent;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.courseenrollment.SkippedStudent;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.courseenrollment.YearSeat;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.student.CreateStudentCommand;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.student.Student;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.student.StudentDetails;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.student.StudentNames;
import bo.edu.univalle.sis.ue6dejunio_api.domain.models.student.StudentStatusChange;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.academicyear.IAcademicYearDomain;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.courseenrollment.ICourseEnrollmentDomain;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.courseenrollment.ICourseEnrollmentService;
import bo.edu.univalle.sis.ue6dejunio_api.domain.ports.student.IStudentDomain;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CourseEnrollmentService implements ICourseEnrollmentService {

    private static final String STATUS_EFFECTIVE = "Effective";
    private static final String STATUS_WITHDRAWN = "Withdrawn";

    private final IStudentDomain studentDomain;
    private final ICourseEnrollmentDomain enrollmentDomain;
    private final IAcademicYearDomain academicYearDomain;
    private final ClosedYearGuard closedYearGuard;
    private final Clock clock;

    public CourseEnrollmentService(
            IStudentDomain studentDomain,
            ICourseEnrollmentDomain enrollmentDomain,
            IAcademicYearDomain academicYearDomain,
            ClosedYearGuard closedYearGuard,
            Clock clock) {
        this.studentDomain = studentDomain;
        this.enrollmentDomain = enrollmentDomain;
        this.academicYearDomain = academicYearDomain;
        this.closedYearGuard = closedYearGuard;
        this.clock = clock;
    }

    @Override
    @Transactional
    public EnrollResult enroll(EnrollToCourseCommand command) {
        return load(command, false);
    }

    @Override
    @Transactional
    public EnrollResult enrollOne(EnrollToCourseCommand command) {
        // The school-age rule belongs to the hand-typed form only; enroll() (the SIE PDF and the
        // spreadsheet) loads the roster as given, so it is checked here and not inside load().
        LocalDate today = LocalDate.now(clock);
        command.students()
                .forEach(s -> StudentBirthDateRule.requireSchoolAge(s.birthDate(), today));
        return load(command, true);
    }

    /**
     * The one load both use cases share. With {@code refuse} set, a row the roster would merely
     * report — seated elsewhere this gestión, or conflicting identifiers — throws instead. It does
     * so before that row writes anything, and the use case's transaction undoes any earlier row.
     */
    private EnrollResult load(EnrollToCourseCommand command, boolean refuse) {
        if (!enrollmentDomain.courseExists(command.courseId())) {
            throw new ResourceNotFoundException("Course", command.courseId());
        }
        // Before the first lookup, and so before any student is created: a roster import is the one
        // enrolment write that also writes students, and none of it may land on a closed year.
        closedYearGuard.requireOpenForCourse(command.courseId());
        // A roster is imported whole, so the three lookups it needs are done once for the whole
        // batch. Asking per student turned a class of forty into a hundred-odd round trips.
        List<Student> rudeHits =
                studentDomain.findByRudeCodeIn(
                        valuesOf(command.students(), CreateStudentCommand::rudeCode));
        List<Student> cardHits =
                studentDomain.findByIdentityCardIn(
                        valuesOf(command.students(), CreateStudentCommand::identityCard));
        // The students already seated in the course: who a row that no RUDE or CI on record matches
        // can still be, found by name. Two indexes over them, because the two kinds of row may
        // claim different people. A row with neither code — the school's name-only spreadsheet —
        // can be any seated student, complete or not: the SIE roster may have seated the course
        // first, and that row is the same child again. A row carrying a code nobody holds can be
        // only an incomplete one, whom it completes: a complete namesake has a RUDE or CI of their
        // own, which the row would have resolved to, so that namesake is somebody else.
        List<Student> seatedStudents = studentDomain.findSeatedInCourse(command.courseId());
        // One object per student across the three lookups. Completing a student updates the object
        // in hand, and a second copy reached by another index would write its stale fields back.
        Map<UUID, Student> onRecord = new LinkedHashMap<>();
        Stream.of(rudeHits, cardHits, seatedStudents)
                .flatMap(List::stream)
                .forEach(s -> onRecord.putIfAbsent(s.getId(), s));
        Map<String, Student> byRude = indexBy(canonical(rudeHits, onRecord), Student::getRudeCode);
        Map<String, Student> byIdentityCard =
                indexBy(canonical(cardHits, onRecord), Student::getIdentityCard);
        Map<String, List<Student>> seatedByName = new HashMap<>();
        Map<String, List<Student>> incompleteByName = new HashMap<>();
        for (Student s : canonical(seatedStudents, onRecord)) {
            indexByName(seatedByName, s);
            if (s.isIncomplete()) {
                indexByName(incompleteByName, s);
            }
        }
        // Every enrolment these students hold in the course, whatever its status, in one query. The
        // loop reads its two decisions off this map — seat still held, or closed row to reopen —
        // rather than asking the database once per name.
        Set<UUID> known = Set.copyOf(onRecord.keySet());
        Map<UUID, String> enrollmentInCourse =
                enrollmentDomain.enrollmentStatusByStudent(command.courseId(), known);
        // And every seat they hold anywhere in the course's gestión, in one more query: the loop
        // reads off it who already sits in a sibling course of the same year.
        Map<UUID, List<YearSeat>> seatsInYear =
                enrollmentDomain.seatsInYearOfCourse(command.courseId(), known).stream()
                        .collect(Collectors.groupingBy(YearSeat::studentId));
        Set<UUID> seatedInCourse =
                enrollmentInCourse.entrySet().stream()
                        .filter(e -> STATUS_EFFECTIVE.equals(e.getValue()))
                        .map(Map.Entry::getKey)
                        .collect(Collectors.toCollection(HashSet::new));
        // Reopened together once the roster has been read: one statement for the whole import
        // instead of one per student who came back.
        Set<UUID> toReactivate = new HashSet<>();

        int created = 0;
        int existing = 0;
        int enrolled = 0;
        int skipped = 0;
        // Students withdrawn this gestión that the roster named. Only the Director's reinstatement
        // puts one back, so the load leaves them alone and reports them. Keyed by id so a file
        // that repeats a name lists them once; the name comes from the row already loaded.
        Map<UUID, SkippedStudent> skippedWithdrawn = new LinkedHashMap<>();
        // Students withdrawn in an earlier gestión that this year's roster names again. The roster
        // is the school taking them back, so the load reinstates and seats them.
        Map<UUID, ReinstatedStudent> reinstated = new LinkedHashMap<>();
        // Students already seated in another course of this gestión. A second seat in the same year
        // is what the Director's reinstatement or transfer decides, never a roster load.
        Map<UUID, EnrolledElsewhere> skippedOtherCourse = new LinkedHashMap<>();
        // Existing students, not withdrawn, that this load did not create: the ones whose past the
        // summary has something to say about. A set, so a repeated row counts once.
        Set<UUID> carriedOver = new HashSet<>();
        Set<UUID> createdNow = new HashSet<>();
        // Rows whose RUDE and CI belong to two different students. They name nobody for certain,
        // so they are left out whole; a set, so a repeated row is reported once.
        Set<EnrollConflict> conflicts = new LinkedHashSet<>();
        // Students on record whose missing fields this load filled in. A set: a repeated row
        // counts once.
        Set<UUID> completed = new HashSet<>();

        for (CreateStudentCommand sc : command.students()) {
            Optional<EnrollConflict> conflict = conflictOf(sc, byRude, byIdentityCard);
            if (conflict.isPresent()) {
                if (refuse) {
                    throw new ConflictException(conflict.get().reason());
                }
                conflicts.add(conflict.get());
                continue;
            }
            Student student = resolve(sc, byRude, byIdentityCard);
            if (student == null) {
                boolean uncoded = sc.rudeCode() == null && sc.identityCard() == null;
                List<Student> namesakes =
                        namesakesOf(sc, uncoded ? seatedByName : incompleteByName);
                if (namesakes.size() > 1) {
                    EnrollConflict ambiguous = ambiguousName(sc, namesakes.size());
                    if (refuse) {
                        throw new ConflictException(ambiguous.reason());
                    }
                    conflicts.add(ambiguous);
                    continue;
                }
                student = namesakes.isEmpty() ? null : namesakes.get(0);
            }
            if (student == null) {
                student = studentDomain.save(buildStudent(sc));
                createdNow.add(student.getId());
                created++;
                // Index what was just created: a PDF that repeats a row must not create it twice,
                // and a spreadsheet that repeats a name with no RUDE or CI must not either.
                index(byRude, student.getRudeCode(), student);
                index(byIdentityCard, student.getIdentityCard(), student);
                if (student.isIncomplete()) {
                    indexByName(incompleteByName, student);
                }
            } else {
                existing++;
                // The object in the index still reads Withdrawn after a reinstatement earlier in
                // this load, so a repeated row of theirs is recognised by id, not by status.
                boolean takenBack = reinstated.containsKey(student.getId());
                // In force in this very course before the load: already enrolled, which is what the
                // skipped count says. Their past is not this load's news, so they join neither the
                // continuing nor the returning group.
                boolean seatedHere =
                        STATUS_EFFECTIVE.equals(enrollmentInCourse.get(student.getId()));
                if (STATUS_WITHDRAWN.equals(student.getStatus()) && !takenBack) {
                    if (leftThisGestion(student.getId(), seatsInYear)) {
                        skippedWithdrawn.putIfAbsent(
                                student.getId(),
                                new SkippedStudent(student.getId(), student.fullName()));
                        continue;
                    }
                    reinstated.put(
                            student.getId(),
                            new ReinstatedStudent(student.getId(), student.fullName()));
                } else if (!createdNow.contains(student.getId()) && !takenBack && !seatedHere) {
                    Optional<EnrolledElsewhere> elsewhere =
                            seatedElsewhere(student, command.courseId(), seatsInYear);
                    if (elsewhere.isPresent()) {
                        if (refuse) {
                            throw new ConflictException(
                                    "El estudiante ya está inscrito en "
                                            + elsewhere.get().courseLabel()
                                            + " de esta gestión.");
                        }
                        skippedOtherCourse.putIfAbsent(student.getId(), elsewhere.get());
                        continue;
                    }
                    carriedOver.add(student.getId());
                }
            }
            // Only for a row that seats the student here, or finds them seated: one left out above
            // describes a student this course does not hold, and is no source for their record.
            if (fillMissing(student, sc, byRude, byIdentityCard)
                    && !createdNow.contains(student.getId())) {
                completed.add(student.getId());
            }
            // add() is false when the id is already there, which covers both a seat still held from
            // an earlier import and the same student appearing twice in this one.
            if (seatedInCourse.add(student.getId())) {
                // Seated here from now on, so a later name-only row of this same file is them too.
                indexByName(seatedByName, student);
                // A closed row is the only way back into a course they already left: UNIQUE
                // (id_student, id_course) leaves nothing to insert alongside it.
                if (enrollmentInCourse.containsKey(student.getId())) {
                    toReactivate.add(student.getId());
                } else {
                    enrollmentDomain.saveEnrollment(student.getId(), command.courseId());
                }
                enrolled++;
            } else {
                skipped++;
            }
        }
        enrollmentDomain.reactivateEnrollments(command.courseId(), toReactivate);
        // The same status change the Director's reinstatement writes, with the loader as the one
        // who decided. The seat itself was written above with everyone else's. Not the Director's
        // reinstate use case itself: it seats into the active gestión rather than the course's,
        // writes its own seat and re-reads the student, which per name would undo the batching.
        for (UUID studentId : reinstated.keySet()) {
            studentDomain.updateStatus(
                    studentId,
                    new StudentStatusChange(STATUS_EFFECTIVE, null, null, command.actorId()));
        }
        int fromPreviousYear = fromPreviousYear(command.courseId(), carriedOver);
        return new EnrollResult(
                command.students().size(),
                created,
                existing,
                fromPreviousYear,
                carriedOver.size() - fromPreviousYear,
                enrolled,
                skipped,
                completed.size(),
                List.copyOf(reinstated.values()),
                List.copyOf(skippedWithdrawn.values()),
                List.copyOf(skippedOtherCourse.values()),
                List.copyOf(conflicts));
    }

    /**
     * The row's RUDE code and identity card each found a student, and not the same one. Resolving
     * by RUDE alone would enrol that student on a row half of which describes somebody else.
     */
    private static Optional<EnrollConflict> conflictOf(
            CreateStudentCommand sc,
            Map<String, Student> byRude,
            Map<String, Student> byIdentityCard) {
        Student byCode = sc.rudeCode() == null ? null : byRude.get(sc.rudeCode());
        Student byCard = sc.identityCard() == null ? null : byIdentityCard.get(sc.identityCard());
        if (byCode == null || byCard == null || byCode.getId().equals(byCard.getId())) {
            return Optional.empty();
        }
        return Optional.of(
                new EnrollConflict(
                        sc.rudeCode(),
                        sc.identityCard(),
                        sc.names() + " " + sc.lastNames(),
                        "El RUDE corresponde a "
                                + byCode.fullName()
                                + " y el CI a "
                                + byCard.fullName()
                                + "."));
    }

    /**
     * Whether a withdrawn student's withdrawal belongs to the course's own gestión.
     *
     * <p>Read off the seats, because that is where a withdrawal leaves its mark: it turns the
     * student's Effective seats in the open years into Withdrawn ones. A student with a seat of
     * either status in this gestión left during it, and only the Director takes them back. One with
     * none left in an earlier gestión, and this year's roster naming them is the school taking them
     * back.
     */
    private static boolean leftThisGestion(UUID studentId, Map<UUID, List<YearSeat>> seatsInYear) {
        return seatsInYear.getOrDefault(studentId, List.of()).stream()
                .anyMatch(
                        seat ->
                                STATUS_WITHDRAWN.equals(seat.status())
                                        || STATUS_EFFECTIVE.equals(seat.status()));
    }

    /**
     * The Effective seat the student already holds in another course of the gestión, named for the
     * summary, or empty when there is none.
     *
     * <p>Never asked about a student already in force in the course being loaded: the caller counts
     * them as already enrolled first. The admin reinstatement and transfer paths can legitimately
     * leave someone with a second seat in the year, and loading their own course again must not
     * report them as lost.
     */
    private static Optional<EnrolledElsewhere> seatedElsewhere(
            Student student, UUID courseId, Map<UUID, List<YearSeat>> seatsInYear) {
        return seatsInYear.getOrDefault(student.getId(), List.of()).stream()
                .filter(seat -> !courseId.equals(seat.courseId()))
                .filter(seat -> STATUS_EFFECTIVE.equals(seat.status()))
                .findFirst()
                .map(
                        seat ->
                                new EnrolledElsewhere(
                                        student.getId(),
                                        student.getRudeCode(),
                                        student.fullName(),
                                        seat.courseLabel()));
    }

    /**
     * How many of these students sat an Effective seat in the gestión before the course's own: one
     * query for the whole set, and none when there is nobody to ask about or nothing before.
     */
    private int fromPreviousYear(UUID courseId, Set<UUID> studentIds) {
        if (studentIds.isEmpty()) {
            return 0;
        }
        return academicYearDomain
                .previousYearIdOfCourse(courseId)
                .map(year -> enrollmentDomain.studentsEffectiveInYear(year, studentIds).size())
                .orElse(0);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResult<CourseStudent> studentsOfCourse(UUID courseId, PageQuery pageQuery) {
        return enrollmentDomain.studentsByCourse(courseId, pageQuery);
    }

    /**
     * The RUDE code identifies the student; the identity card is the fallback the ministry allows.
     */
    private static Student resolve(
            CreateStudentCommand sc,
            Map<String, Student> byRude,
            Map<String, Student> byIdentityCard) {
        Student student = sc.rudeCode() == null ? null : byRude.get(sc.rudeCode());
        if (student != null) {
            return student;
        }
        return sc.identityCard() == null ? null : byIdentityCard.get(sc.identityCard());
    }

    private static Set<String> valuesOf(
            List<CreateStudentCommand> students, Function<CreateStudentCommand, String> field) {
        return students.stream().map(field).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private static Map<String, Student> indexBy(
            List<Student> students, Function<Student, String> key) {
        Map<String, Student> index = new HashMap<>();
        for (Student s : students) {
            index(index, key.apply(s), s);
        }
        return index;
    }

    private static void index(Map<String, Student> index, String key, Student student) {
        if (key != null) {
            index.putIfAbsent(key, student);
        }
    }

    private static List<Student> canonical(List<Student> found, Map<UUID, Student> onRecord) {
        return found.stream().map(s -> onRecord.get(s.getId())).toList();
    }

    private static void indexByName(Map<String, List<Student>> byName, Student student) {
        byName.computeIfAbsent(
                        StudentNames.normalizedFullName(student.getLastNames(), student.getNames()),
                        k -> new ArrayList<>())
                .add(student);
    }

    /**
     * The students of the given name index who carry the row's name and contradict none of its
     * fields.
     *
     * <p>A field the student already holds must equal the row's, or be absent from the row: two
     * people can share a name, and a RUDE or birth date on record that differs from the file's says
     * this is the other one.
     */
    private static List<Student> namesakesOf(
            CreateStudentCommand sc, Map<String, List<Student>> byName) {
        return byName
                .getOrDefault(
                        StudentNames.normalizedFullName(sc.lastNames(), sc.names()), List.of())
                .stream()
                .filter(s -> agrees(s.getRudeCode(), sc.rudeCode()))
                .filter(s -> agrees(s.getIdentityCard(), sc.identityCard()))
                .filter(s -> agrees(s.getBirthDate(), sc.birthDate()))
                .filter(s -> agrees(s.getGender(), sc.gender()))
                .toList();
    }

    private static boolean agrees(Object onRecord, Object inRow) {
        return onRecord == null || inRow == null || onRecord.equals(inRow);
    }

    /**
     * More than one student of the course fits the row. Picking either would hand one child's RUDE
     * to the other, or seat a name-only row as the wrong child, so the row is left out and the
     * staff sort it out by hand.
     */
    private static EnrollConflict ambiguousName(CreateStudentCommand sc, int candidates) {
        return new EnrollConflict(
                sc.rudeCode(),
                sc.identityCard(),
                sc.names() + " " + sc.lastNames(),
                "Hay "
                        + candidates
                        + " estudiantes llamados "
                        + StudentNames.normalizedFullName(sc.lastNames(), sc.names())
                        + " en este curso: no se puede saber a cuál corresponde la fila.");
    }

    /**
     * Fills the student's missing RUDE, CI, birth date and gender from the row, and reports whether
     * anything was missing that the row had.
     *
     * <p>Never overwrites: a value on record stays, whatever the file says. The names stay too —
     * they are what the student was found by.
     *
     * <p>A RUDE or CI filled in here cannot belong to another student. Resolution looks the row's
     * codes up before it ever reaches a name, and the codes written during this load are indexed as
     * they are written, so a code anyone holds already resolved the row to that holder.
     */
    private boolean fillMissing(
            Student student,
            CreateStudentCommand sc,
            Map<String, Student> byRude,
            Map<String, Student> byIdentityCard) {
        if (!student.isIncomplete()) {
            return false;
        }
        StudentDetails current = detailsOf(student);
        StudentDetails merged =
                new StudentDetails(
                        firstPresent(student.getRudeCode(), sc.rudeCode()),
                        firstPresent(student.getIdentityCard(), sc.identityCard()),
                        student.getNames(),
                        student.getLastNames(),
                        firstPresent(student.getBirthDate(), sc.birthDate()),
                        firstPresent(student.getGender(), sc.gender()));
        if (merged.equals(current)) {
            return false;
        }
        studentDomain.updateDetails(student.getId(), merged);
        student.setRudeCode(merged.rudeCode());
        student.setIdentityCard(merged.identityCard());
        student.setBirthDate(merged.birthDate());
        student.setGender(merged.gender());
        index(byRude, merged.rudeCode(), student);
        index(byIdentityCard, merged.identityCard(), student);
        return true;
    }

    private static StudentDetails detailsOf(Student s) {
        return new StudentDetails(
                s.getRudeCode(),
                s.getIdentityCard(),
                s.getNames(),
                s.getLastNames(),
                s.getBirthDate(),
                s.getGender());
    }

    private static <T> T firstPresent(T onRecord, T inRow) {
        return onRecord != null ? onRecord : inRow;
    }

    private Student buildStudent(CreateStudentCommand sc) {
        return Student.builder()
                .rudeCode(sc.rudeCode())
                .identityCard(sc.identityCard())
                .names(sc.names())
                .lastNames(sc.lastNames())
                .birthDate(sc.birthDate())
                .gender(sc.gender())
                .status(STATUS_EFFECTIVE)
                .build();
    }
}
