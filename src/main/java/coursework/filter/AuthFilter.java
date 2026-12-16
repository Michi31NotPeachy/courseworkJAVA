package coursework.filter;

import coursework.util.Web;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.annotation.WebFilter;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import java.io.IOException;

/** RBAC: проверка сессии и роли для всех /api/* (кроме /api/auth/*). */
@WebFilter("/api/*")
public class AuthFilter implements Filter {

    @Override
    public void init(FilterConfig filterConfig) {}

    @Override
    public void destroy() {}

    @Override
    public void doFilter(ServletRequest rq, ServletResponse rs, FilterChain chain) throws IOException, ServletException {
        HttpServletRequest req = (HttpServletRequest) rq;
        HttpServletResponse resp = (HttpServletResponse) rs;
        resp.setCharacterEncoding("UTF-8");
        resp.setContentType("application/json;charset=UTF-8");

        String path = req.getRequestURI().substring(req.getContextPath().length());
        if (path.startsWith("/api/auth/")) {
            chain.doFilter(rq, rs);
            return;
        }
        HttpSession ses = req.getSession(false);
        if (ses == null || ses.getAttribute("userId") == null) {
            Web.error(resp, 401, "Требуется вход в систему");
            return;
        }
        String role = (String) ses.getAttribute("role");
        String need = null;
        if (path.startsWith("/api/admin/")) need = "ADMIN";
        else if (path.startsWith("/api/teacher/")) need = "TEACHER";
        else if (path.startsWith("/api/student/")) need = "STUDENT";
        else if (path.startsWith("/api/curator/")) need = "CURATOR";

        boolean allowed = need == null || need.equals(role) || ("ADMIN".equals(role) && "CURATOR".equals(need));
        if (!allowed) {
            Web.error(resp, 403, "Раздел недоступен для роли " + role);
            return;
        }
        chain.doFilter(rq, rs);
    }
}
