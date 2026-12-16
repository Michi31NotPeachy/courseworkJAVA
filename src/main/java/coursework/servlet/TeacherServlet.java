package coursework.servlet;

import coursework.service.Analytics;
import coursework.util.BaseServlet;
import coursework.util.Db;
import coursework.util.Grading;
import coursework.util.Web;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Преподаватель: занятия, посещаемость, контрольные точки, оценки, журнал. */
@WebServlet("/api/teacher/*")
public class TeacherServlet extends BaseServlet {
    private static final Set<String> STATUSES = new HashSet<>(Arrays.asList("PRESENT", "ABSENT", "LATE", "EXCUSED"));

    @Override
    protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
        String m = req.getMethod();
        String[] s = segs(req);
        String a = s.length > 0 ? s[0] : "";
        int uid = Web.userId(req);

        if (m.equals("GET")) {
            if (a.equals("assignments") && s.length == 1) {
                Web.send(resp, Db.query("SELECT ta.id, d.name AS discipline, g.name AS group_name, se.name AS semester, "
                        + "(SELECT COUNT(*) FROM students st WHERE st.group_id = ta.group_id) AS students_count "
                        + "FROM teaching_assignments ta JOIN disciplines d ON d.id = ta.discipline_id "
                        + "JOIN study_groups g ON g.id = ta.group_id JOIN semesters se ON se.id = ta.semester_id "
                        + "WHERE ta.teacher_id = ? ORDER BY ta.id", uid));
            } else if (a.equals("assignments") && s.length == 3) {
                int aid = Web.num(s[1]);
                requireOwnAssignment(aid, uid);
                if (s[2].equals("lessons")) {
                    Web.send(resp, Db.query("SELECT l.id, l.lesson_date, l.topic, "
                            + "(SELECT COUNT(*) FROM attendance x WHERE x.lesson_id = l.id) AS marked "
                            + "FROM lessons l WHERE l.assignment_id = ? ORDER BY l.lesson_date DESC, l.id DESC", aid));
                } else if (s[2].equals("journal")) {
                    Web.send(resp, journal(aid));
                } else {
                    notFound(resp);
                }
            } else if (a.equals("lessons") && s.length == 2) {
                int lid = Web.num(s[1]);
                Map<String, Object> lesson = lessonOwn(lid, uid);
                Web.send(resp, Web.map("lesson", lesson, "roster", Db.query(
                        "SELECT s.id AS student_id, u.full_name, s.record_book, a.status FROM lessons l "
                                + "JOIN teaching_assignments ta ON ta.id = l.assignment_id "
                                + "JOIN students s ON s.group_id = ta.group_id "
                                + "JOIN users u ON u.id = s.user_id "
                                + "LEFT JOIN attendance a ON a.lesson_id = l.id AND a.student_id = s.id "
                                + "WHERE l.id = ? ORDER BY u.full_name", lid)));
            } else {
                notFound(resp);
            }
            return;
        }

        if (!m.equals("POST")) {
            notFound(resp);
            return;
        }
        Map<String, Object> b = Web.body(req);

        if (a.equals("lessons") && s.length == 1) {
            int aid = Web.num(b.get("assignmentId"));
            requireOwnAssignment(aid, uid);
            long id = Db.insert("INSERT INTO lessons (assignment_id, lesson_date, topic) VALUES (?, ?, ?)",
                    aid, Web.date(b.get("lessonDate")), Web.str(b.get("topic")));
            Web.send(resp, Web.map("id", id));
        } else if (a.equals("lessons") && s.length == 3 && s[2].equals("attendance")) {
            int lid = Web.num(s[1]);
            lessonOwn(lid, uid);
            Object st = b.get("statuses");
            if (!(st instanceof Map)) throw new IllegalArgumentException("Нет данных о статусах");
            for (Map.Entry<?, ?> e : ((Map<?, ?>) st).entrySet()) {
                String status = Web.str(e.getValue());
                if (status.isEmpty()) continue;
                if (!STATUSES.contains(status)) throw new IllegalArgumentException("Недопустимый статус: " + status);
                int sid = Web.num(e.getKey());
                if (Db.one("SELECT s.id FROM students s JOIN lessons l ON l.id = ? "
                        + "JOIN teaching_assignments ta ON ta.id = l.assignment_id AND ta.group_id = s.group_id "
                        + "WHERE s.id = ?", lid, sid) == null) {
                    throw new IllegalArgumentException("Студент " + sid + " не входит в группу занятия");
                }
                Db.update("INSERT INTO attendance (lesson_id, student_id, status) VALUES (?, ?, ?) "
                        + "ON DUPLICATE KEY UPDATE status = VALUES(status)", lid, sid, status);
            }
            Web.send(resp, Web.map("ok", true));
        } else if (a.equals("control-points") && s.length == 1) {
            int aid = Web.num(b.get("assignmentId"));
            requireOwnAssignment(aid, uid);
            String wt = Web.str(b.get("workType"));
            if (!Analytics.WEIGHTS.containsKey(wt)) throw new IllegalArgumentException("Вид работы: CONTROL, LAB или EXAM");
            String title = Web.str(b.get("title"));
            if (title.isEmpty()) throw new IllegalArgumentException("Укажите название контрольной точки");
            String due = Web.nullIfBlank(Web.str(b.get("dueDate"))) == null ? null : Web.date(b.get("dueDate"));
            // максимум всегда 5 (пятибалльная шкала), поле maxScore из запроса не читаем
            long id = Db.insert("INSERT INTO control_points (assignment_id, title, work_type, max_score, due_date) "
                    + "VALUES (?, ?, ?, ?, ?)", aid, title, wt, Grading.MAX_MARK, due);
            Web.send(resp, Web.map("id", id));
        } else if (a.equals("grades") && s.length == 1) {
            int cpId = Web.num(b.get("controlPointId"));
            int sid = Web.num(b.get("studentId"));
            Map<String, Object> cp = Db.one("SELECT ta.group_id FROM control_points cp "
                    + "JOIN teaching_assignments ta ON ta.id = cp.assignment_id "
                    + "WHERE cp.id = ? AND ta.teacher_id = ?", cpId, uid);
            if (cp == null) throw new SecurityException("Контрольная точка не найдена или дисциплина не ваша");
            if (Db.one("SELECT id FROM students WHERE id = ? AND group_id = ?", sid, cp.get("group_id")) == null) {
                throw new IllegalArgumentException("Студент не входит в группу этой дисциплины");
            }
            double raw = Web.dbl(b.get("score"));
            if (raw != Math.floor(raw) || !Grading.isValidMark((int) raw)) {
                throw new IllegalArgumentException("Оценка: целое число от " + Grading.MIN_MARK
                        + " до " + Grading.MAX_MARK);
            }
            Db.update("INSERT INTO grades (control_point_id, student_id, score) VALUES (?, ?, ?) "
                    + "ON DUPLICATE KEY UPDATE score = VALUES(score)", cpId, sid, (int) raw);
            Web.send(resp, Web.map("ok", true));
        } else {
            notFound(resp);
        }
    }

    private static void requireOwnAssignment(int aid, int uid) throws Exception {
        if (Db.one("SELECT id FROM teaching_assignments WHERE id = ? AND teacher_id = ?", aid, uid) == null) {
            throw new SecurityException("Вы не ведёте эту дисциплину у этой группы");
        }
    }

    private static Map<String, Object> lessonOwn(int lid, int uid) throws Exception {
        Map<String, Object> l = Db.one("SELECT l.id, l.lesson_date, l.topic, d.name AS discipline, g.name AS group_name "
                + "FROM lessons l JOIN teaching_assignments ta ON ta.id = l.assignment_id "
                + "JOIN disciplines d ON d.id = ta.discipline_id JOIN study_groups g ON g.id = ta.group_id "
                + "WHERE l.id = ? AND ta.teacher_id = ?", lid, uid);
        if (l == null) throw new SecurityException("Занятие не найдено или дисциплина не ваша");
        return l;
    }

    /**
     * Журнал: студенты группы × контрольные точки.
     * final — итоговая оценка 2..5 (или null), finalPercent — итог в процентах.
     */
    private static Map<String, Object> journal(int aid) throws Exception {
        List<Map<String, Object>> cps = Db.query("SELECT id, title, work_type, max_score, due_date "
                + "FROM control_points WHERE assignment_id = ? ORDER BY due_date, id", aid);
        List<Map<String, Object>> students = Db.query("SELECT s.id AS student_id, u.full_name, s.record_book "
                + "FROM teaching_assignments ta JOIN students s ON s.group_id = ta.group_id "
                + "JOIN users u ON u.id = s.user_id WHERE ta.id = ? ORDER BY u.full_name", aid);
        List<Map<String, Object>> grades = Db.query("SELECT g.student_id, g.control_point_id, g.score FROM grades g "
                + "JOIN control_points cp ON cp.id = g.control_point_id WHERE cp.assignment_id = ?", aid);
        for (Map<String, Object> st : students) {
            int sid = Web.num(st.get("student_id"));
            Map<String, Object> gm = new LinkedHashMap<>();
            for (Map<String, Object> g : grades) {
                if (Web.num(g.get("student_id")) == sid) gm.put(String.valueOf(g.get("control_point_id")), g.get("score"));
            }
            st.put("grades", gm);
            Double p = Analytics.finalScore(sid, aid);
            st.put("final", p == null ? null : Grading.toMark(p));
            st.put("finalPercent", p == null ? null : Web.round(p));
        }
        return Web.map("controlPoints", cps, "students", students);
    }
}