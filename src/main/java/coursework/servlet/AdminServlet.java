package coursework.servlet;

import coursework.service.Analytics;
import coursework.util.BaseServlet;
import coursework.util.Db;
import coursework.util.Web;

import javax.servlet.annotation.MultipartConfig;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.Part;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Администратор: учётные записи, справочники, назначения, импорт CSV, запуск планировщика. */
@WebServlet("/api/admin/*")
@MultipartConfig(maxFileSize = 2 * 1024 * 1024)
public class AdminServlet extends BaseServlet {
    private static final List<String> ROLES = Arrays.asList("STUDENT", "TEACHER", "CURATOR", "ADMIN");

    @Override
    protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
        String m = req.getMethod();
        String[] s = segs(req);
        String a = s.length > 0 ? s[0] : "";

        if (m.equals("GET")) {
            switch (a) {
                case "users":
                    Web.send(resp, Db.query("SELECT u.id, u.login, u.full_name, u.role, u.active, g.name AS group_name, "
                            + "st.record_book FROM users u LEFT JOIN students st ON st.user_id = u.id "
                            + "LEFT JOIN study_groups g ON g.id = st.group_id ORDER BY u.role, u.full_name"));
                    return;
                case "groups":
                    Web.send(resp, Db.query("SELECT g.id, g.name, g.curator_id, u.full_name AS curator_name, "
                            + "(SELECT COUNT(*) FROM students st WHERE st.group_id = g.id) AS students_count "
                            + "FROM study_groups g LEFT JOIN users u ON u.id = g.curator_id ORDER BY g.name"));
                    return;
                case "disciplines":
                    Web.send(resp, Db.query("SELECT id, name FROM disciplines ORDER BY name"));
                    return;
                case "semesters":
                    Web.send(resp, Db.query("SELECT id, name, start_date, end_date FROM semesters ORDER BY start_date"));
                    return;
                case "assignments":
                    Web.send(resp, Db.query("SELECT ta.id, u.full_name AS teacher, d.name AS discipline, g.name AS group_name, "
                            + "se.name AS semester FROM teaching_assignments ta JOIN users u ON u.id = ta.teacher_id "
                            + "JOIN disciplines d ON d.id = ta.discipline_id JOIN study_groups g ON g.id = ta.group_id "
                            + "JOIN semesters se ON se.id = ta.semester_id ORDER BY ta.id"));
                    return;
                default:
                    notFound(resp);
                    return;
            }
        }

        if (a.equals("import") && m.equals("POST")) {
            importCsv(req, resp);
            return;
        }
        if (a.equals("run-scheduler") && m.equals("POST")) {
            Web.send(resp, Web.map("flagged", Analytics.checkAttendance()));
            return;
        }
        if (!m.equals("POST")) {
            notFound(resp);
            return;
        }

        Map<String, Object> b = Web.body(req);
        switch (a) {
            case "users":
                if (s.length == 2 && s[1].equals("toggle")) toggleUser(b, req, resp);
                else createUser(b, resp);
                return;
            case "groups": {
                String name = Web.str(b.get("name"));
                if (name.isEmpty()) throw new IllegalArgumentException("Укажите название группы");
                Db.insert("INSERT INTO study_groups (name, curator_id) VALUES (?, ?)", name,
                        Web.optInt(Web.str(b.get("curatorId"))));
                Web.send(resp, Web.map("ok", true));
                return;
            }
            case "disciplines": {
                String name = Web.str(b.get("name"));
                if (name.isEmpty()) throw new IllegalArgumentException("Укажите название дисциплины");
                Db.insert("INSERT INTO disciplines (name) VALUES (?)", name);
                Web.send(resp, Web.map("ok", true));
                return;
            }
            case "semesters": {
                String name = Web.str(b.get("name"));
                String from = Web.date(b.get("startDate")), to = Web.date(b.get("endDate"));
                if (name.isEmpty()) throw new IllegalArgumentException("Укажите название семестра");
                if (from.compareTo(to) > 0) throw new IllegalArgumentException("Начало семестра позже окончания");
                Db.insert("INSERT INTO semesters (name, start_date, end_date) VALUES (?, ?, ?)", name, from, to);
                Web.send(resp, Web.map("ok", true));
                return;
            }
            case "assignments": {
                Db.insert("INSERT INTO teaching_assignments (teacher_id, discipline_id, group_id, semester_id) VALUES (?, ?, ?, ?)",
                        Web.num(b.get("teacherId")), Web.num(b.get("disciplineId")),
                        Web.num(b.get("groupId")), Web.num(b.get("semesterId")));
                Web.send(resp, Web.map("ok", true));
                return;
            }
            default:
                notFound(resp);
        }
    }

    private static void createUser(Map<String, Object> b, HttpServletResponse resp) throws Exception {
        String login = Web.str(b.get("login")), pass = Web.str(b.get("password"));
        String name = Web.str(b.get("fullName")), role = Web.str(b.get("role"));
        if (!login.matches("[A-Za-z0-9_.]{3,50}")) throw new IllegalArgumentException("Логин: 3–50 латинских букв, цифр, точек или _");
        if (pass.length() < 4) throw new IllegalArgumentException("Пароль: минимум 4 символа");
        if (name.isEmpty()) throw new IllegalArgumentException("Укажите ФИО");
        if (!ROLES.contains(role)) throw new IllegalArgumentException("Неизвестная роль");

        if (role.equals("STUDENT")) {
            int gid = Web.num(b.get("groupId"));
            String book = Web.str(b.get("recordBook"));
            if (book.isEmpty()) throw new IllegalArgumentException("Укажите номер зачётки");
            if (Db.one("SELECT id FROM students WHERE record_book = ?", book) != null) {
                throw new IllegalArgumentException("Зачётка " + book + " уже существует");
            }
            long uid = insertUser(login, pass, name, role);
            Db.update("INSERT INTO students (user_id, group_id, record_book) VALUES (?, ?, ?)", uid, gid, book);
        } else {
            insertUser(login, pass, name, role);
        }
        Web.send(resp, Web.map("ok", true));
    }

    private static long insertUser(String login, String pass, String name, String role) throws Exception {
        return Db.insert("INSERT INTO users (login, password_hash, full_name, role) VALUES (?, ?, ?, ?)",
                login, Web.sha256(pass), name, role);
    }

    private static void toggleUser(Map<String, Object> b, HttpServletRequest req, HttpServletResponse resp) throws Exception {
        int id = Web.num(b.get("id"));
        if (id == Web.userId(req)) throw new IllegalArgumentException("Нельзя отключить собственную учётную запись");
        Db.update("UPDATE users SET active = ? WHERE id = ?", Boolean.TRUE.equals(b.get("active")) ? 1 : 0, id);
        Web.send(resp, Web.map("ok", true));
    }

    /** Импорт студентов: формат login;password;full_name;group;record_book. Ошибки собираются по строкам. */
    private static void importCsv(HttpServletRequest req, HttpServletResponse resp) throws Exception {
        Part part = req.getPart("file");
        if (part == null || part.getSize() == 0) throw new IllegalArgumentException("Выберите непустой CSV-файл");
        List<String> lines = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(part.getInputStream(), StandardCharsets.UTF_8))) {
            String l;
            while ((l = br.readLine()) != null) {
                String t = l.replace("\uFEFF", "").trim();
                if (!t.isEmpty()) lines.add(t);
            }
        }
        if (lines.isEmpty()) throw new IllegalArgumentException("Файл пуст");
        String delim = lines.get(0).contains(";") ? ";" : ",";

        Map<String, Integer> groups = new HashMap<>();
        for (Map<String, Object> g : Db.query("SELECT id, name FROM study_groups")) {
            groups.put((String) g.get("name"), Web.num(g.get("id")));
        }
        Set<String> seenLogins = new HashSet<>(), seenBooks = new HashSet<>();
        List<Map<String, Object>> errors = new ArrayList<>();
        int total = 0, imported = 0;

        for (int i = 0; i < lines.size(); i++) {
            int lineNo = i + 1;
            String[] c = lines.get(i).split(delim, -1);
            for (int k = 0; k < c.length; k++) c[k] = c[k].trim();
            if (i == 0 && c[0].equalsIgnoreCase("login")) continue;
            total++;
            if (c.length < 5) {
                errors.add(Web.map("line", lineNo, "message", "ожидается 5 колонок: login;password;full_name;group;record_book"));
                continue;
            }
            String login = c[0], pass = c[1], name = c[2], group = c[3], book = c[4];
            String problem = null;
            if (!login.matches("[A-Za-z0-9_.]{3,50}")) problem = "логин: 3–50 латинских символов, цифр, точек или _";
            else if (pass.length() < 4) problem = "пароль короче 4 символов";
            else if (name.isEmpty()) problem = "не указано ФИО";
            else if (!groups.containsKey(group)) problem = "группа '" + group + "' не найдена";
            else if (book.isEmpty()) problem = "не указан номер зачётки";
            else if (!seenLogins.add(login) || Db.one("SELECT id FROM users WHERE login = ?", login) != null) problem = "логин уже занят";
            else if (!seenBooks.add(book) || Db.one("SELECT id FROM students WHERE record_book = ?", book) != null) problem = "номер зачётки уже существует";
            if (problem != null) {
                errors.add(Web.map("line", lineNo, "message", problem));
                continue;
            }
            try {
                long uid = insertUser(login, pass, name, "STUDENT");
                Db.update("INSERT INTO students (user_id, group_id, record_book) VALUES (?, ?, ?)", uid, groups.get(group), book);
                imported++;
            } catch (Exception e) {
                errors.add(Web.map("line", lineNo, "message", "ошибка записи: " + e.getMessage()));
            }
        }
        Web.send(resp, Web.map("total", total, "imported", imported, "errors", errors));
    }
}
