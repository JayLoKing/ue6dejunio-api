// Load test: the whole school working at once, as on the last days of a trimester.
//
// Each virtual user (VU) is one staff member with their own account, replaying the
// requests the web client fires on the screens they use most. The request list for each
// screen mirrors the web client (ue6dejunio-web), including the per-criterion and
// per-event fan-out of the score sheet.
//
// Run against a DISPOSABLE database with fictitious data, never against production:
// the journey writes scores and attendance.
//
//   k6 run -e BASE_URL=http://localhost:8190/api -e PASSWORD=... -e YEAR_ID=2 \
//          -e TRIMESTER=3 -e TODAY=2026-11-19 load-tests/k6/school-peak.js
//
// Not covered: the notifications SSE stream (k6 has no EventSource client). Each open
// session holds one such connection in production.

import http from 'k6/http';
import { check, group, sleep } from 'k6';
import { Counter } from 'k6/metrics';

const BASE = __ENV.BASE_URL || 'http://localhost:8190/api';
const PASSWORD = __ENV.PASSWORD;
const YEAR_ID = Number(__ENV.YEAR_ID || 2);
const TRIMESTER = Number(__ENV.TRIMESTER || 3);
const TODAY = __ENV.TODAY;
const PEAK_VUS = Number(__ENV.PEAK_VUS || 30);
const HOLD = __ENV.HOLD || '6m';

// Homeroom teachers whose 2026 course has students, then the two technical teachers,
// the Director and the Secretary. VUs beyond the list reuse accounts in order, like a
// teacher working from a second device.
const ACCOUNTS = [
    { email: 'director', role: 'director' },
    { email: 'secretary', role: 'secretary' },
    ...[
        'marcela.rojas', 'hernan.villca', 'silvia.apaza', 'gladys.huanca', 'ramiro.poma',
        'wilfredo.yujra', 'norma.tarqui', 'freddy.machaca', 'elizabeth.colque', 'ruben.nina',
        'carmen.alanoca', 'victor.coaquira', 'martha.zenteno', 'oscar.callisaya',
        'yolanda.laura', 'german.cori',
    ].map((u) => ({ email: u, role: 'homeroom' })),
    { email: 'ana.choque', role: 'technical' },
    { email: 'pedro.gutierrez', role: 'technical' },
];
const DOMAIN = '@ue6local.bo';
const ROLE_EMAILS = { director: 'rosa.mamani', secretary: 'jorge.condori' };

const rateLimited = new Counter('rate_limited_429');

export const options = {
    scenarios: {
        school_peak: {
            executor: 'ramping-vus',
            startVUs: 0,
            stages: [
                { duration: '2m', target: PEAK_VUS },
                { duration: HOLD, target: PEAK_VUS },
                { duration: '1m', target: 0 },
            ],
            gracefulRampDown: '30s',
        },
    },
    thresholds: {
        http_req_failed: ['rate<0.01'],
        http_req_duration: ['p(95)<2000'],
    },
    summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

// Per-VU session state; k6 gives each VU its own copy of module scope.
let session = null;

function account() {
    const a = ACCOUNTS[(__VU - 1) % ACCOUNTS.length];
    const local = ROLE_EMAILS[a.email] || a.email;
    return { email: local + DOMAIN, role: a.role };
}

function login() {
    const a = account();
    const res = http.post(`${BASE}/auth/login`, JSON.stringify({ email: a.email, password: PASSWORD }), {
        headers: { 'Content-Type': 'application/json' },
        tags: { name: 'POST /auth/login' },
    });
    track(res);
    if (!check(res, { 'login 200': (r) => r.status === 200 })) {
        return null;
    }
    const body = res.json();
    return { token: body.accessToken, userId: body.userId, courseId: body.courseId, role: a.role };
}

function track(res) {
    if (res.status === 429) {
        rateLimited.add(1);
    }
}

function params(name) {
    return { headers: { Authorization: `Bearer ${session.token}` }, tags: { name } };
}

function get(path, name) {
    let res = http.get(`${BASE}${path}`, params(name));
    if (res.status === 401) {
        session = login() || session;
        res = http.get(`${BASE}${path}`, params(name));
    }
    track(res);
    check(res, { [`${name} 2xx`]: (r) => r.status >= 200 && r.status < 300 });
    return res;
}

function post(path, body, name) {
    const p = params(name);
    p.headers['Content-Type'] = 'application/json';
    const res = http.post(`${BASE}${path}`, JSON.stringify(body), p);
    track(res);
    check(res, { [`${name} 2xx`]: (r) => r.status >= 200 && r.status < 300 });
    return res;
}

function jsonOr(res, fallback) {
    try {
        return res.status === 200 ? res.json() : fallback;
    } catch (e) {
        return fallback;
    }
}

function think(min, max) {
    sleep(min + Math.random() * (max - min));
}

function pick(list) {
    return list[Math.floor(Math.random() * list.length)];
}

// Every page: the sidebar (teachers) and the notification bell.
function shell() {
    let classGroups = [];
    if (session.role === 'homeroom' || session.role === 'technical') {
        classGroups = jsonOr(get(`/teachers/${session.userId}/class-groups`, 'GET /teachers/{id}/class-groups'), []);
    }
    get('/notifications/unread-count', 'GET /notifications/unread-count');
    if (session.role === 'director') {
        get('/users/director-handover', 'GET /users/director-handover');
    }
    return classGroups;
}

function centralizer(courseId, trimester, limit) {
    return get(
        `/gradebook/centralizer?id_course=${courseId}&trimester=${trimester}&offset=1&limit=${limit}&sort=asc`,
        'GET /gradebook/centralizer',
    );
}

function homeroomDashboard() {
    group('dashboard (homeroom)', () => {
        for (const t of [1, 2, 3, TRIMESTER]) {
            centralizer(session.courseId, t, 200);
        }
        get(`/courses/${session.courseId}/attendance-stats?trimester=${TRIMESTER}`, 'GET /courses/{id}/attendance-stats');
        get(`/courses/${session.courseId}/risk?trimester=${TRIMESTER}`, 'GET /courses/{id}/risk');
    });
}

function scoreSheet(classGroups) {
    if (!classGroups.length) {
        return;
    }
    const cg = pick(classGroups);
    group('score sheet', () => {
        get(`/class-groups/${cg.id}/risk?trimester=${TRIMESTER}`, 'GET /class-groups/{id}/risk');
        const criteria = jsonOr(
            get(`/criteria?id_class_group=${cg.id}&trimester=${TRIMESTER}`, 'GET /criteria'),
            [],
        );
        if (!criteria.length) {
            return;
        }
        // The sheet shows one dimension tab at a time.
        const dimension = pick(criteria).dimension;
        const shown = criteria.filter((c) => c.dimension === dimension);
        const saved = [];
        for (const c of shown) {
            const events = jsonOr(get(`/assessment-events?id_criterion=${c.id}`, 'GET /assessment-events'), []);
            if (events.length) {
                for (const e of events) {
                    const scores = jsonOr(
                        get(`/assessment-scores/event/${e.id}`, 'GET /assessment-scores/event/{id}'),
                        [],
                    );
                    saved.push(...scores);
                }
            } else {
                const scores = jsonOr(
                    get(`/assessment-scores/criterion/${c.id}`, 'GET /assessment-scores/criterion/{id}'),
                    [],
                );
                saved.push(...scores);
            }
        }
        think(5, 10);
        // Typing marks: re-save a few existing ones with the same value, so the data
        // stays as seeded while the write path (validation, upsert, recompute) still runs.
        for (let i = 0; i < Math.min(3, saved.length); i++) {
            const s = pick(saved);
            const body = { id_course_enrollment: s.courseEnrollmentId, score: s.score };
            if (s.eventId) {
                body.id_assessment_event = s.eventId;
            } else {
                body.id_criterion = s.criterionId;
            }
            post('/assessment-scores', body, 'POST /assessment-scores');
            think(1, 3);
        }
    });
}

function dailyAttendance() {
    group('daily attendance', () => {
        const res = get(
            `/gradebook/attendance?id_course=${session.courseId}&offset=1&limit=200&sort=asc&date=${TODAY}`,
            'GET /gradebook/attendance',
        );
        const page = jsonOr(res, {});
        const rows = page.content || page.items || page.data || [];
        const records = rows
            .map((r) => r.courseEnrollmentId || r.id_course_enrollment || r.enrollmentId)
            .filter((id) => !!id)
            .map((id) => ({ id_course_enrollment: id, status: 'Present' }));
        think(10, 20);
        if (records.length) {
            post('/attendance/daily/batch', { date: TODAY, records }, 'POST /attendance/daily/batch');
        }
    });
}

function courseCentralizer() {
    group('centralizer', () => {
        centralizer(session.courseId, TRIMESTER, 30);
    });
}

function directorJourney() {
    group('dashboard (director)', () => {
        for (const t of [1, 2, 3, TRIMESTER]) {
            get(`/gradebook/course-summary?id_academic_year=${YEAR_ID}&trimester=${t}`, 'GET /gradebook/course-summary');
        }
        get(`/risk/course-summary?id_academic_year=${YEAR_ID}&trimester=${TRIMESTER}`, 'GET /risk/course-summary');
    });
}

function secretaryJourney() {
    group('dashboard (secretary)', () => {
        get(`/students/movement-summary?id_academic_year=${YEAR_ID}`, 'GET /students/movement-summary');
    });
}

export default function () {
    if (!session) {
        session = login();
        if (!session) {
            think(5, 10);
            return;
        }
        think(2, 4);
    }
    const classGroups = shell();
    think(3, 6);

    if (session.role === 'homeroom') {
        homeroomDashboard();
        think(5, 10);
        scoreSheet(classGroups);
        think(5, 10);
        dailyAttendance();
        think(5, 10);
        courseCentralizer();
    } else if (session.role === 'technical') {
        scoreSheet(classGroups);
    } else if (session.role === 'director') {
        directorJourney();
    } else {
        secretaryJourney();
    }
    think(10, 20);
}
