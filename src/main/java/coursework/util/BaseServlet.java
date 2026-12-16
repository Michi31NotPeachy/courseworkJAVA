package coursework.util;

import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpServlet;
import java.io.IOException;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.Arrays;

/** Базовый сервлет: JSON-ответы, единая обработка ошибок (400/403/409/500). */
public abstract class BaseServlet extends HttpServlet {

    /** Бизнес-логика; внутри проверяйте req.getMethod() и сегменты пути. */
    protected abstract void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception;

    @Override
    protected void service(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        req.setCharacterEncoding("UTF-8");
        resp.setCharacterEncoding("UTF-8");
        resp.setContentType("application/json;charset=UTF-8");
        try {
            handle(req, resp);
        } catch (SQLIntegrityConstraintViolationException e) {
            Web.error(resp, 409, "Запись уже существует или нарушена связь с другими данными");
        } catch (SQLException e) {
            Web.error(resp, 500, "Ошибка БД: " + e.getMessage());
        } catch (IllegalArgumentException e) {
            Web.error(resp, 400, e.getMessage());
        } catch (SecurityException e) {
            Web.error(resp, 403, e.getMessage());
        } catch (ServletException | IOException e) {
            throw e;
        } catch (Exception e) {
            Web.error(resp, 500, "Внутренняя ошибка: " + e);
        }
    }

    /** Сегменты пути после имени сервлета: /lessons/5/attendance -> [lessons, 5, attendance]. */
    protected static String[] segs(HttpServletRequest req) {
        String pi = req.getPathInfo();
        if (pi == null) return new String[0];
        return Arrays.stream(pi.split("/")).filter(x -> !x.isEmpty()).toArray(String[]::new);
    }

    protected static void notFound(HttpServletResponse r) throws IOException {
        Web.error(r, 404, "Метод или адрес не найден");
    }
}
