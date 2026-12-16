package coursework.listener;

import coursework.service.Analytics;

import javax.servlet.ServletContextEvent;
import javax.servlet.ServletContextListener;
import javax.servlet.annotation.WebListener;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Планировщик: раз в неделю проверяет пропуски и рассылает уведомления. */
@WebListener
public class SchedulerListener implements ServletContextListener {
    private ScheduledExecutorService exec;

    @Override
    public void contextInitialized(ServletContextEvent sce) {
        exec = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "attendance-scheduler");
            t.setDaemon(true);
            return t;
        });
        // первый запуск через 1 минуту после старта, далее каждые 7 дней
        exec.scheduleAtFixedRate(() -> {
            try {
                int n = Analytics.checkAttendance();
                System.out.println("[scheduler] студентов с превышением пропусков: " + n);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }, 1, 7 * 24 * 60, TimeUnit.MINUTES);
    }

    @Override
    public void contextDestroyed(ServletContextEvent sce) {
        if (exec != null) exec.shutdownNow();
    }
}
