package coursework.servlet;

import coursework.util.BaseServlet;
import coursework.util.Db;
import coursework.util.Web;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import java.util.Map;

/** Вход/выход, текущий пользователь, уведомления. */
@WebServlet("/api/auth/*")
public class AuthServlet extends BaseServlet {

    @Override
    protected void handle(HttpServletRequest req, HttpServletResponse resp) throws Exception {
        String m = req.getMethod();
        String[] s = segs(req);
        String a = s.length > 0 ? s[0] : "";
        HttpSession ses = req.getSession(false);
        boolean authed = ses != null && ses.getAttribute("userId") != null;

        if (m.equals("POST") && a.equals("login")) {
            Map<String, Object> b = Web.body(req);
            Map<String, Object> u = Db.one(
                    "SELECT id, full_name, role, password_hash FROM users WHERE login = ? AND active = 1",
                    Web.str(b.get("login")));
            if (u == null || !Web.sha256(Web.str(b.get("password"))).equals(u.get("password_hash"))) {
                Web.error(resp, 401, "Неверный логин или пароль");
                return;
            }
            HttpSession newSes = req.getSession(true);
            newSes.setAttribute("userId", Web.num(u.get("id")));
            newSes.setAttribute("role", u.get("role"));
            newSes.setAttribute("fullName", u.get("full_name"));
            Web.send(resp, Web.map("userId", Web.num(u.get("id")), "role", u.get("role"), "fullName", u.get("full_name")));
        } else if (m.equals("POST") && a.equals("logout")) {
            if (ses != null) ses.invalidate();
            Web.send(resp, Web.map("ok", true));
        } else if (m.equals("GET") && a.equals("me")) {
            if (!authed) {
                Web.error(resp, 401, "Не авторизован");
                return;
            }
            Web.send(resp, Web.map("userId", ses.getAttribute("userId"), "role", ses.getAttribute("role"),
                    "fullName", ses.getAttribute("fullName")));
        } else if (m.equals("GET") && a.equals("notifications")) {
            if (!authed) {
                Web.error(resp, 401, "Не авторизован");
                return;
            }
            Web.send(resp, Db.query(
                    "SELECT id, message, is_read, created_at FROM notifications WHERE user_id = ? ORDER BY id DESC LIMIT 100",
                    Web.userId(req)));
        } else if (m.equals("POST") && a.equals("notifications") && s.length == 2 && s[1].equals("read")) {
            if (!authed) {
                Web.error(resp, 401, "Не авторизован");
                return;
            }
            Db.update("UPDATE notifications SET is_read = 1 WHERE user_id = ?", Web.userId(req));
            Web.send(resp, Web.map("ok", true));
        } else {
            notFound(resp);
        }
    }
}
