package coursework.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/** Вспомогательные методы: JSON, разбор параметров, сессия, хеш пароля. */
public final class Web {

    /** Формат даты и времени для JSON (например, 2024-09-01 10:00). */
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** Создаёт JSON-сериализатор для типа T по заданной функции преобразования в строку. */
    private static <T> JsonSerializer<T> ser(Function<T, String> f) {
        return (src, type, ctx) -> new JsonPrimitive(f.apply(src));
    }

    private static final Gson GSON = new GsonBuilder()
            .serializeNulls()
            .registerTypeAdapter(LocalDateTime.class, ser((LocalDateTime d) -> d.format(DATE_TIME)))
            .registerTypeAdapter(LocalDate.class, ser((LocalDate d) -> d.toString()))
            .registerTypeAdapter(LocalTime.class, ser((LocalTime t) -> t.toString()))
            .registerTypeAdapter(Timestamp.class, ser((Timestamp t) -> t.toLocalDateTime().format(DATE_TIME)))
            .registerTypeAdapter(java.sql.Date.class, ser((java.sql.Date d) -> d.toLocalDate().toString()))
            .create();

    private Web() {}

    public static void send(HttpServletResponse r, Object body) throws IOException {
        r.getWriter().write(GSON.toJson(body));
    }

    public static void send(HttpServletResponse r, int status, Object body) throws IOException {
        r.setStatus(status);
        send(r, body);
    }

    public static void error(HttpServletResponse r, int status, String msg) throws IOException {
        send(r, status, map("error", msg));
    }

    public static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> body(HttpServletRequest req) throws IOException {
        Map<String, Object> m = GSON.fromJson(req.getReader(), Map.class);
        return m == null ? new HashMap<String, Object>() : m;
    }

    public static String str(Object o) {
        return o == null ? "" : o.toString().trim();
    }

    public static String nullIfBlank(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }

    public static int num(Object o) {
        try {
            return (int) Double.parseDouble(str(o));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Некорректное число: " + o);
        }
    }

    public static Integer optInt(String s) {
        return nullIfBlank(s) == null ? null : num(s);
    }

    public static double dbl(Object o) {
        if (o instanceof Number) return ((Number) o).doubleValue();
        try {
            return Double.parseDouble(str(o));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Некорректное число: " + o);
        }
    }

    public static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    public static String date(Object o) {
        String s = str(o);
        try {
            return LocalDate.parse(s).toString();
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Некорректная дата '" + s + "' (нужен формат ГГГГ-ММ-ДД)");
        }
    }

    public static String sha256(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static int userId(HttpServletRequest req) {
        return (Integer) req.getSession().getAttribute("userId");
    }

    public static String role(HttpServletRequest req) {
        return (String) req.getSession().getAttribute("role");
    }

    public static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }

    public static void sendFile(HttpServletResponse r, String name, byte[] data) throws IOException {
        r.setContentType("application/octet-stream");
        r.setHeader("Content-Disposition", "attachment; filename=\"" + URLEncoder.encode(name, "UTF-8").replace("+", "%20") + "\"");
        r.getOutputStream().write(data);
    }
}