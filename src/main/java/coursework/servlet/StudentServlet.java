package coursework.servlet;

import coursework.service.Analytics;
import coursework.util.BaseServlet;
import coursework.util.Db;
import coursework.util.Web;
import coursework.util.Grading;

import javax.servlet.annotation.MultipartConfig;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.Part;
import java.util.List;
import java.util.Map;

/** Студент: оценки, посещаемость, расписание, справки об уважительных пропусках. */
@WebServlet("/api/student/*")
@MultipartConfig(maxFileSize = 5 * 1024 * 1024)
public class StudentServlet extends BaseServlet {

    @Override
    protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
        String m = req.getMethod();
        String[] s = segs(req);
        String a = s.length > 0 ? s[0] : "";
        int uid = Web.userId(req);

        if (m.equals("GET") && a.equals("overview")) {
            overview(uid, resp);
        } else if (m.equals("GET") && a.equals("schedule")) {
            Web.send(resp, Db.query("SELECT l.id, l.lesson_date, l.topic, d.name AS discipline, u.full_name AS teacher, "
                    + "a.status AS my_status FROM lessons l "
                    + "JOIN teaching_assignments ta ON ta.id = l.assignment_id "
                    + "JOIN disciplines d ON d.id = ta.discipline_id "
                    + "JOIN users u ON u.id = ta.teacher_id "
                    + "JOIN students st ON st.group_id = ta.group_id AND st.user_id = ? "
                    + "LEFT JOIN attendance a ON a.lesson_id = l.id AND a.student_id = st.id "
                    + "ORDER BY l.lesson_date, l.id", uid));
        } else if (m.equals("GET") && a.equals("certificates") && s.length == 1) {
            Web.send(resp, Db.query("SELECT c.id, c.date_from, c.date_to, c.description, c.file_name, c.status, "
                    + "c.curator_comment, c.created_at FROM certificates c "
                    + "JOIN students st ON st.id = c.student_id WHERE st.user_id = ? ORDER BY c.id DESC", uid));
        } else if (m.equals("GET") && a.equals("certificates") && s.length == 3 && s[2].equals("file")) {
            Map<String, Object> f = Db.one("SELECT c.file_name, c.file_data FROM certificates c "
                    + "JOIN students st ON st.id = c.student_id WHERE c.id = ? AND st.user_id = ?", Web.num(s[1]), uid);
            if (f == null || f.get("file_name") == null) throw new IllegalArgumentException("Файл не найден");
            Web.sendFile(resp, (String) f.get("file_name"), (byte[]) f.get("file_data"));
        } else if (m.equals("POST") && a.equals("certificates")) {
            String from = Web.date(req.getParameter("dateFrom"));
            String to = Web.date(req.getParameter("dateTo"));
            if (from.compareTo(to) > 0) throw new IllegalArgumentException("Дата начала позже даты окончания");
            String desc = Web.str(req.getParameter("description"));
            if (desc.isEmpty()) throw new IllegalArgumentException("Укажите причину пропуска");
            String fileName = null;
            byte[] data = null;
            Part p = req.getPart("file");
            if (p != null && p.getSize() > 0) {
                fileName = p.getSubmittedFileName();
                data = Web.readAll(p.getInputStream());
            }
            long id = Db.insert("INSERT INTO certificates (student_id, date_from, date_to, description, file_name, file_data) "
                    + "VALUES ((SELECT id FROM students WHERE user_id = ?), ?, ?, ?, ?, ?)",
                    uid, from, to, desc, fileName, data);
            Web.send(resp, Web.map("id", id));
        } else {
            notFound(resp);
        }
    }

    private static void overview(int uid, HttpServletResponse resp) throws Exception {
        Map<String, Object> st = Db.one("SELECT s.id, s.group_id, s.record_book, u.full_name, g.name AS group_name "
                + "FROM students s JOIN users u ON u.id = s.user_id JOIN study_groups g ON g.id = s.group_id "
                + "WHERE s.user_id = ?", uid);
        if (st == null) throw new SecurityException("Профиль студента не найден");
        int sid = Web.num(st.get("id"));

        List<Map<String, Object>> disc = Db.query("SELECT ta.id AS assignment_id, d.name AS discipline, "
                + "u.full_name AS teacher, se.name AS semester FROM teaching_assignments ta "
                + "JOIN disciplines d ON d.id = ta.discipline_id JOIN users u ON u.id = ta.teacher_id "
                + "JOIN semesters se ON se.id = ta.semester_id WHERE ta.group_id = ? ORDER BY d.name", st.get("group_id"));
        for (Map<String, Object> d : disc) {
            int aid = Web.num(d.get("assignment_id"));
            Double f = Analytics.finalScore(sid, aid);
            d.put("final", f == null ? null : Grading.toMark(f));
            d.put("finalPercent", f == null ? null : Web.round(f));
            Analytics.Attendance att = Analytics.attendance(sid, aid, null, null);
            d.put("lessons", att.total);
            d.put("attended", att.attended);
            d.put("attendance", att.percent);

            // Оценки по контрольным точкам для таблиц на фронтенде
            List<Map<String, Object>> grades = Db.query(
                    "SELECT cp.title, cp.work_type, cp.max_score, g.score "
                            + "FROM control_points cp "
                            + "LEFT JOIN grades g ON g.control_point_id = cp.id AND g.student_id = ? "
                            + "WHERE cp.assignment_id = ? ORDER BY cp.due_date, cp.id", sid, aid);
            d.put("grades", grades);
        }
        Double avg = Analytics.average(sid, null);
        Analytics.Attendance all = Analytics.attendance(sid, null, null, null);
        Web.send(resp, Web.map("student", st, "disciplines", disc,
                "average", avg == null ? null : Web.round(avg),
                "attendance", all.percent,
                "debts", Analytics.debts(sid, null, null, null)));
    }
}
