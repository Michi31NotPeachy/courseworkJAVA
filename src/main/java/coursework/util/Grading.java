package coursework.util;

/** Пятибалльная шкала оценок и правила задолженности. */
public final class Grading {

    public static final int MIN_MARK = 2;
    public static final int MAX_MARK = 5;
    /** Процент от максимума, ниже которого фиксируется задолженность (оценка 2). */
    public static final double DEBT_PERCENT = 60.0;

    private Grading() {}

    /** Процент от максимума (0..100) -> оценка 2..5. */
    public static int toMark(double percent) {
        if (percent >= 90) return 5;
        if (percent >= 75) return 4;
        if (percent >= DEBT_PERCENT) return 3;
        return 2;
    }

    /** Средний балл по шкале 0..5 из процента. */
    public static double toAverage(double percent) {
        return Web.round(percent / 20.0);
    }

    /** Текстовое название оценки. */
    public static String name(int mark) {
        switch (mark) {
            case 5:  return "отлично";
            case 4:  return "хорошо";
            case 3:  return "удовлетворительно";
            default: return "неудовлетворительно";
        }
    }

    /** Допустимое значение оценки, которую вводит преподаватель. */
    public static boolean isValidMark(int score) {
        return score >= MIN_MARK && score <= MAX_MARK;
    }

    /** Задолженность: процент ниже порога. */
    public static boolean isDebt(double percent) {
        return percent < DEBT_PERCENT;
    }
}