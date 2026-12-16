package coursework.service;

import coursework.util.Db;
import coursework.util.Grading;
import coursework.util.Web;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Расчёты: итоговые оценки и рейтинг, посещаемость, задолженности, зона риска, уведомления. */
public final class Analytics {

    /** Веса видов работ, сумма = 100. */
    public static final Map<String, Integer> WEIGHTS = new LinkedHashMap<>();
    static {
        WEIGHTS.put("CONTROL", 40);
        WEIGHTS.put("LAB", 30);
        WEIGHTS.put("EXAM", 30);
    }

    /** Посещаемость ниже этого процента попадает в зону риска и в уведомления. */
    public static final double ATTENDANCE_MIN = 75.0;
    /** Средний балл (шкала 2..5) ниже этого значения попадает в зону риска. */
    public static final double RISK_AVERAGE = 3.0;

    private Analytics() {}

    /** Посещаемость за период. percent == null, если занятий ещё нет. */
    public static final class Attendance {
        public final int total;     // занятий учтено (EXCUSED не учитывается)
        public final int attended;  // PRESENT + LATE
        public final Double percent;

        Attendance(int total, int attended) {
            this.total = total;
            this.attended = attended;
            this.percent = total == 0 ? null : Web.round(attended * 100.0 / total);
        }
    }

    /**
     * Итог по дисциплине в процентах от максимума (0..100): взвешенная сумма средних процентов
     * по видам работ. Веса отсутствующих видов не учитываются. null, если оценок нет.
     */
    public static Double finalScore(int studentId, int assignmentId) throws SQLException {
        Map<String, double[]> acc = new HashMap<>();
        for (Map<String, Object> r : Db.query(
                "SELECT cp.work_type, cp.max_score, g.score FROM control_points cp "
                        + "JOIN grades g ON g.control_point_id = cp.id AND g.student_id = ? "
                        + "WHERE cp.assignment_id = ?", studentId, assignmentId)) {
            double pct = Web.dbl(r.get("score")) / Web.dbl(r.get("max_score")) * 100.0;
            double[] a = acc.computeIfAbsent((String) r.get("work_type"), k -> new double[2]);
            a[0] += pct;
            a[1]++;
        }
        double sum = 0, wsum = 0;
        for (Map.Entry<String, Integer> w : WEIGHTS.entrySet()) {
            double[] a = acc.get(w.getKey());
            if (a != null) {
                sum += w.getValue() * (a[0] / a[1]);
                wsum += w.getValue();
            }
        }
        return wsum == 0 ? null : sum / wsum;
    }

    /** Итоговая оценка по дисциплине: 2..5 или null, если оценок нет. */
    public static Integer finalMark(int studentId, int assignmentId) throws SQLException {
        Double p = finalScore(studentId, assignmentId);
        return p == null ? null : Grading.toMark(p);
    }

    /** Средний балл студента по дисциплинам группы (или по одной дисциплине), шкала 0..5. */
    public static Double average(int studentId, Integer assignmentId) throws SQLException {
        double s = 0;
        int n = 0;
        for (Map<String, Object> a : Db.query(
                "SELECT ta.id FROM teaching_assignments ta "
                        + "JOIN students st ON st.group_id = ta.group_id AND st.id = ? "
                        + "WHERE (? IS NULL OR ta.id = ?)", studentId, assignmentId, assignmentId)) {
            Double f = finalScore(studentId, Web.num(a.get("id")));
            if (f != null) {
                s += f;
                n++;
            }
        }
        return n == 0 ? null : Grading.toAverage(s / n);
    }

    /** Посещаемость за период: учитываются все занятия, кроме EXCUSED. */
    public static Attendance attendance(int studentId, Integer assignmentId, String from, String to) throws SQLException {
        Map<String, Object> r = Db.one(
                "SELECT COUNT(*) AS total, COALESCE(SUM(a.status IN ('PRESENT', 'LATE')), 0) AS attended "
                        + "FROM attendance a JOIN lessons l ON l.id = a.lesson_id "
                        + "JOIN teaching_assignments ta ON ta.id = l.assignment_id "
                        + "WHERE a.student_id = ? AND a.status <> 'EXCUSED' AND (? IS NULL OR ta.id = ?) "
                        + "AND (? IS NULL OR l.lesson_date >= ?) AND (? IS NULL OR l.lesson_date <= ?)",
                studentId, assignmentId, assignmentId, from, from, to, to);
        return new Attendance(Web.num(r.get("total")), Web.num(r.get("attended")));
    }

    /** Задолженности: оценка ниже 60% от максимума (то есть 2 балла) или нет оценки после срока сдачи. */
    public static int debts(int studentId, Integer assignmentId, String from, String to) throws SQLException {
        String today = LocalDate.now().toString();
        int n = 0;
        for (Map<String, Object> r : Db.query(
                "SELECT cp.max_score, cp.due_date, g.score FROM control_points cp "
                        + "JOIN teaching_assignments ta ON ta.id = cp.assignment_id "
                        + "JOIN students s ON s.group_id = ta.group_id AND s.id = ? "
                        + "LEFT JOIN grades g ON g.control_point_id = cp.id AND g.student_id = s.id "
                        + "WHERE (? IS NULL OR ta.id = ?) "
                        + "AND (? IS NULL OR cp.due_date >= ?) AND (? IS NULL OR cp.due_date <= ?)",
                studentId, assignmentId, assignmentId, from, from, to, to)) {
            Object score = r.get("score");
            if (score == null) {
                Object due = r.get("due_date");
                if (due != null && due.toString().compareTo(today) < 0) n++;
            } else {
                double pct = Web.dbl(score) / Web.dbl(r.get("max_score")) * 100.0;
                if (Grading.isDebt(pct)) n++;
            }
        }
        return n;
    }

    public static void notify(int userId, String message) throws SQLException {
        Db.update("INSERT INTO notifications (user_id, message) VALUES (?, ?)", userId, message);
    }

    /** Планировщик: проверяет посещаемость всех студентов, при низкой уведомляет студента и куратора. */
    public static int checkAttendance() throws SQLException {
        int flagged = 0;
        List<Map<String, Object>> students = Db.query(
                "SELECT s.id, s.user_id, g.curator_id, u.full_name FROM students s "
                        + "JOIN study_groups g ON g.id = s.group_id JOIN users u ON u.id = s.user_id");
        for (Map<String, Object> s : students) {
            Attendance att = attendance(Web.num(s.get("id")), null, null, null);
            if (att.percent == null || att.percent >= ATTENDANCE_MIN) continue;
            String msg = String.format(Locale.US, "Посещаемость %.1f%% ниже порога %.0f%%",
                    att.percent, ATTENDANCE_MIN);
            notify(Web.num(s.get("user_id")), msg);
            if (s.get("curator_id") != null) {
                notify(Web.num(s.get("curator_id")), s.get("full_name") + ": " + msg);
            }
            flagged++;
        }
        return flagged;
    }

    /** Отчёт по группе с фильтрами (дисциплина, период). Студенты сортируются по среднему баллу. */
    public static Map<String, Object> groupReport(int groupId, Integer assignmentId, String from, String to) throws SQLException {
        Map<String, Object> group = Db.one(
                "SELECT g.id, g.name, u.full_name AS curator FROM study_groups g "
                        + "LEFT JOIN users u ON u.id = g.curator_id WHERE g.id = ?", groupId);
        if (group == null) throw new IllegalArgumentException("Группа не найдена");
        List<Map<String, Object>> students = Db.query(
                "SELECT s.id AS student_id, u.full_name, s.record_book FROM students s "
                        + "JOIN users u ON u.id = s.user_id WHERE s.group_id = ? ORDER BY u.full_name", groupId);

        double avgSum = 0, attSum = 0;
        int avgN = 0, attN = 0, debtTotal = 0, risk = 0;
        for (Map<String, Object> st : students) {
            int sid = Web.num(st.get("student_id"));
            Double avg = average(sid, assignmentId);
            Attendance att = attendance(sid, assignmentId, from, to);
            int debts = debts(sid, assignmentId, from, to);
            boolean atRisk = (avg != null && avg < RISK_AVERAGE)
                    || debts > 0
                    || (att.percent != null && att.percent < ATTENDANCE_MIN);

            st.put("avg", avg == null ? null : Web.round(avg));
            st.put("attendance", att.percent);   // null, если занятий ещё не было
            st.put("lessons", att.total);
            st.put("attended", att.attended);
            st.put("debts", debts);
            st.put("risk", atRisk);

            if (avg != null) {
                avgSum += avg;
                avgN++;
            }
            if (att.percent != null) {
                attSum += att.percent;
                attN++;
            }
            debtTotal += debts;
            if (atRisk) risk++;
        }

        students.sort((x, y) -> {
            Object a = x.get("avg"), b = y.get("avg");
            if (a == null || b == null) return a == null ? (b == null ? 0 : 1) : -1;
            return Double.compare(Web.dbl(b), Web.dbl(a));
        });
        for (int i = 0; i < students.size(); i++) {
            students.get(i).put("rank", students.get(i).get("avg") == null ? null : i + 1);
        }

        Map<String, Object> summary = Web.map(
                "students", students.size(),
                "avg_score", avgN == 0 ? null : Web.round(avgSum / avgN),
                "attendance", attN == 0 ? null : Web.round(attSum / attN),
                "debts", debtTotal,
                "risk", risk);
        return Web.map("group", group, "summary", summary, "students", students);
    }
}