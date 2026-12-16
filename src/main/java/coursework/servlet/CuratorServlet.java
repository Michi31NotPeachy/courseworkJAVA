package coursework.servlet;

import coursework.service.Analytics;
import coursework.util.BaseServlet;
import coursework.util.Db;
import coursework.util.Web;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Куратор / деканат: отчёты, зона риска, справки, экспорт ведомости. Администратор имеет тот же доступ. */
@WebServlet("/api/curator/*")
public class CuratorServlet extends BaseServlet {

    @Override
    protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
        String m = req.getMethod();
        String[] s = segs(req);
        String a = s.length > 0 ? s[0] : "";

        if (m.equals("GET")) {
            switch (a) {
                case "assignments": {
                    int gid = groupFor(req);
                    Web.send(resp, Db.query("SELECT ta.id, d.name AS discipline, u.full_name AS teacher "
                            + "FROM teaching_assignments ta JOIN disciplines d ON d.id = ta.discipline_id "
                            + "JOIN users u ON u.id = ta.teacher_id WHERE ta.group_id = ? ORDER BY d.name", gid));
                    return;
                }
                case "report":
                    Web.send(resp, report(req));
                    return;
                case "risk": {
                    Map<String, Object> rep = report(req);
                    List<Map<String, Object>> risky = new ArrayList<>();
                    for (Map<String, Object> st : castList(rep.get("students"))) {
                        if (Boolean.TRUE.equals(st.get("risk"))) risky.add(st);
                    }
                    Web.send(resp, Web.map("group", rep.get("group"), "students", risky));
                    return;
                }
                case "export":
                    exportCsv(req, resp);
                    return;
                case "certificates": {
                    if (s.length == 1) {
                        String status = Web.str(req.getParameter("status"));
                        Web.send(resp, Db.query("SELECT c.id, c.student_id, s.user_id, c.date_from, c.date_to, c.description, "
                                + "c.file_name, c.status, c.curator_comment, c.created_at, u.full_name AS student, "
                                + "s.record_book, g.name AS group_name FROM certificates c "
                                + "JOIN students s ON s.id = c.student_id JOIN users u ON u.id = s.user_id "
                                + "JOIN study_groups g ON g.id = s.group_id "
                                + "WHERE (? = 'ADMIN' OR g.curator_id = ?) AND (? = '' OR c.status = ?) ORDER BY c.id DESC",
                                Web.role(req), Web.userId(req), status, status));
                        return;
                    }
                    if (s.length == 3 && s[2].equals("file")) {
                        Map<String, Object> f = Db.one("SELECT c.file_name, c.file_data FROM certificates c "
                                + "JOIN students st ON st.id = c.student_id JOIN study_groups g ON g.id = st.group_id "
                                + "WHERE c.id = ? AND (? = 'ADMIN' OR g.curator_id = ?)",
                                Web.num(s[1]), Web.role(req), Web.userId(req));
                        if (f == null || f.get("file_name") == null) throw new IllegalArgumentException("Файл не найден");
                        Web.sendFile(resp, (String) f.get("file_name"), (byte[]) f.get("file_data"));
                        return;
                    }
                    notFound(resp);
                    return;
                }
                default:
                    notFound(resp);
                    return;
            }
        }

        if (m.equals("POST") && a.equals("certificates") && s.length == 3 && s[2].equals("decision")) {
            decide(Web.num(s[1]), Web.body(req), req, resp);
        } else {
            notFound(resp);
        }
    }

    /** Группа: для куратора — закреплённая; для администратора — параметр groupId (по умолчанию первая). */
    private static int groupFor(HttpServletRequest req) throws Exception {
        String p = Web.nullIfBlank(req.getParameter("groupId"));
        if (p != null && Web.role(req).equals("ADMIN")) return Web.num(p);
        if (Web.role(req).equals("ADMIN")) {
            Map<String, Object> first = Db.one("SELECT id FROM study_groups ORDER BY id LIMIT 1");
            if (first == null) throw new IllegalArgumentException("Нет ни одной группы");
            return Web.num(first.get("id"));
        }
        Map<String, Object> g = Db.one("SELECT id FROM study_groups WHERE curator_id = ?", Web.userId(req));
        if (g == null) throw new SecurityException("За вами не закреплена группа");
        return Web.num(g.get("id"));
    }

    private static Map<String, Object> report(HttpServletRequest req) throws Exception {
        Integer aid = Web.optInt(req.getParameter("assignmentId"));
        String from = Web.nullIfBlank(req.getParameter("from"));
        String to = Web.nullIfBlank(req.getParameter("to"));
        if (from != null) from = Web.date(from);
        if (to != null) to = Web.date(to);
        return Analytics.groupReport(groupFor(req), aid, from, to);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> castList(Object o) {
        return (List<Map<String, Object>>) o;
    }

    private static void exportCsv(HttpServletRequest req, HttpServletResponse resp) throws Exception {
        Map<String, Object> rep = report(req);
        resp.setContentType("text/csv;charset=UTF-8");
        resp.setHeader("Content-Disposition", "attachment; filename=\"vedomost.csv\"");
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("Рейтинг;ФИО;Зачётка;Средний балл;Посещаемость, %;Задолженности;Риск\r\n");
        for (Map<String, Object> st : castList(rep.get("students"))) {
            sb.append(st.get("rank") == null ? "" : st.get("rank")).append(';')
                    .append(cell(st.get("full_name"))).append(';')
                    .append(cell(st.get("record_book"))).append(';')
                    .append(cell(st.get("avg") == null ? "" : st.get("avg").toString().replace('.', ','))).append(';')
                    .append(cell(st.get("attendance") == null ? "" : st.get("attendance").toString().replace('.', ','))).append(';')
                    .append(st.get("debts")).append(';')
                    .append(Boolean.TRUE.equals(st.get("risk")) ? "да" : "нет").append("\r\n");
        }
        resp.getWriter().write(sb.toString());
    }

    private static String cell(Object o) {
        return "\"" + (o == null ? "" : o.toString()).replace("\"", "\"\"") + "\"";
    }

    /** Решение куратора по справке. При подтверждении пропуски за период становятся «уважительными». */
    private static void decide(int certId, Map<String, Object> b, HttpServletRequest req, HttpServletResponse resp) throws Exception {
        Map<String, Object> c = Db.one("SELECT c.id, c.status, c.date_from, c.date_to, c.student_id, s.user_id "
                + "FROM certificates c JOIN students s ON s.id = c.student_id "
                + "JOIN study_groups g ON g.id = s.group_id WHERE c.id = ? AND (? = 'ADMIN' OR g.curator_id = ?)",
                certId, Web.role(req), Web.userId(req));
        if (c == null) throw new SecurityException("Справка не найдена или группа не ваша");
        if (!"PENDING".equals(c.get("status"))) throw new IllegalArgumentException("Справка уже рассмотрена");

        String decision = Web.str(b.get("decision"));
        String comment = Web.str(b.get("comment"));
        if (!decision.equals("APPROVED") && !decision.equals("REJECTED")) throw new IllegalArgumentException("Решение: APPROVED или REJECTED");
        if (decision.equals("REJECTED") && comment.isEmpty()) throw new IllegalArgumentException("Укажите причину отклонения");

        Db.update("UPDATE certificates SET status = ?, curator_comment = ? WHERE id = ?", decision, comment, certId);
        String period = c.get("date_from") + " — " + c.get("date_to");
        int userId = Web.num(c.get("user_id"));
        if (decision.equals("APPROVED")) {
            int changed = Db.update("UPDATE attendance a JOIN lessons l ON l.id = a.lesson_id "
                    + "SET a.status = 'EXCUSED' WHERE a.student_id = ? AND a.status = 'ABSENT' "
                    + "AND l.lesson_date BETWEEN ? AND ?", c.get("student_id"), c.get("date_from"), c.get("date_to"));
            Analytics.notify(userId, "Справка за " + period + " подтверждена. Пропусков переведено в «уважительно»: " + changed);
        } else {
            Analytics.notify(userId, "Справка за " + period + " отклонена: " + comment);
        }
        Web.send(resp, Web.map("ok", true));
    }
}
