package archivefever.ui.components;

import archivefever.model.DiaryDay;
import archivefever.ui.theme.AppColors;
import archivefever.ui.theme.AppFonts;
import javax.swing.*;
import java.awt.*;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * The diary's month on the binder paper: a day with sentences is dark with a red dot for
 * each (three at most) and opens that day; an empty or future day is faint and does
 * nothing. Under it, the latest days with sentences.
 */
public final class DiaryCalendar extends JComponent {
    private static final DateTimeFormatter MONTH=DateTimeFormatter.ofPattern("MMMM yyyy",Locale.ENGLISH);
    private static final DateTimeFormatter DAY=DateTimeFormatter.ofPattern("EEE, MMM d",Locale.ENGLISH);
    private static final String[] WEEKDAYS={"S","M","T","W","T","F","S"};
    private static final Color RED=new Color(155,44,44), CIRCLE=new Color(155,44,44,24), FAINT=new Color(133,122,106,150);
    private static final float FIRST_COLUMN=39.6f, COLUMN=40.7f, ROW=43.7f;
    private static final int NAV_Y=22, WEEKDAY_Y=59, GRID_TOP=74, RECENT_GAP=9, RECENT_LINE=26, RECENT_X=19;
    private final Consumer<LocalDate> picked;
    private final Consumer<YearMonth> monthWanted;
    private YearMonth month=YearMonth.now();
    private Map<LocalDate,Integer> counts=Map.of();
    private List<DiaryDay> recent=List.of();
    private LocalDate today=LocalDate.now(), selected;

    /**
     * @param picked gets a day the user opened, from the month or the recent pages
     * @param monthWanted gets the month before or after, whose days the caller loads and opens
     */
    public DiaryCalendar(Consumer<LocalDate> picked,Consumer<YearMonth> monthWanted) {
        this.picked=picked;this.monthWanted=monthWanted;
        setLayout(null);setOpaque(false);
    }

    /**
     * Shows a month.
     * @param days the days of the month with sentences
     * @param recent the latest days with sentences, newest first
     * @param selected the day the diary shows, circled when it is in this month
     */
    public void open(YearMonth month,List<DiaryDay> days,List<DiaryDay> recent,LocalDate today,LocalDate selected) {
        this.month=month;this.recent=List.copyOf(recent);this.today=today;this.selected=selected;
        counts=days.stream().collect(Collectors.toMap(DiaryDay::date,DiaryDay::count,Integer::sum));
        rebuild();
    }

    public YearMonth month() {return month;}

    private void rebuild() {
        removeAll();
        add(button("이전 달",50,NAV_Y-17,22,24,()->monthWanted.accept(month.minusMonths(1))));
        if(month.isBefore(YearMonth.from(today)))add(button("다음 달",236,NAV_Y-17,22,24,()->monthWanted.accept(month.plusMonths(1))));
        for(int day=1;day<=month.lengthOfMonth();day++) {
            LocalDate date=month.atDay(day);
            if(!opens(date))continue;
            Point at=cell(date);
            add(button("날짜 "+date,at.x-20,at.y-4,40,38,()->picked.accept(date)));
        }
        int y=recentTop()+RECENT_GAP+29;
        for(int i=0;i<recent.size();i++) {
            LocalDate date=recent.get(i).date();
            add(button("최근 페이지 "+i,RECENT_X-3,y+i*RECENT_LINE-3,200,24,()->picked.accept(date)));
        }
        setPreferredSize(new Dimension(BinderPage.sheetSize().width,
                Math.max(BinderPage.sheetSize().height,y+recent.size()*RECENT_LINE+20)));
        revalidate();repaint();
    }

    private boolean opens(LocalDate date) {return counts.getOrDefault(date,0)>0 && !date.isAfter(today);}

    private int weeks() {
        int lead=month.atDay(1).getDayOfWeek().getValue()%7;
        return (lead+month.lengthOfMonth()+6)/7;
    }

    /** The middle of a day's column, and the top of its number. */
    private Point cell(LocalDate date) {
        int lead=month.atDay(1).getDayOfWeek().getValue()%7, index=lead+date.getDayOfMonth()-1;
        return new Point(Math.round(FIRST_COLUMN+(index%7)*COLUMN),Math.round(GRID_TOP+(index/7)*ROW));
    }

    private int recentTop() {return Math.round(GRID_TOP+weeks()*ROW);}

    private static JButton button(String name,int x,int y,int width,int height,Runnable action) {
        JButton button=new JButton();
        button.setBounds(x,y,width,height);
        button.setBorder(null);button.setOpaque(false);button.setContentAreaFilled(false);button.setFocusPainted(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.getAccessibleContext().setAccessibleName(name);
        button.addActionListener(e->action.run());
        return button;
    }

    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D g=(Graphics2D)graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        int middle=BinderPage.sheetSize().width/2;
        Font nav=AppFonts.typewriter(17);
        centered(g,MONTH.format(month),nav,AppColors.INK,middle,NAV_Y);
        centered(g,"‹",nav,AppColors.INK,61,NAV_Y);
        if(month.isBefore(YearMonth.from(today)))centered(g,"›",nav,AppColors.INK,247,NAV_Y);
        Font weekday=AppFonts.typewriter(11);
        for(int i=0;i<7;i++)centered(g,WEEKDAYS[i],weekday,AppColors.LIGHT_BROWN,Math.round(FIRST_COLUMN+i*COLUMN),WEEKDAY_Y);
        Font number=AppFonts.typewriter(15);
        for(int day=1;day<=month.lengthOfMonth();day++) {
            LocalDate date=month.atDay(day);
            Point at=cell(date);
            if(date.equals(selected)) {
                g.setColor(CIRCLE);g.fillOval(at.x-15,at.y-7,30,30);
                g.setColor(RED);g.setStroke(new BasicStroke(1.3f));g.drawOval(at.x-15,at.y-7,30,30);
            }
            boolean opens=opens(date);
            centered(g,Integer.toString(day),number,opens?AppColors.INK:FAINT,at.x,at.y+12);
            if(!opens)continue;
            int dots=Math.min(3,counts.get(date));
            g.setColor(RED);
            for(int i=0;i<dots;i++)g.fillOval(at.x-dots*2+i*4,at.y+18,3,3);
        }
        int top=recentTop();
        g.setFont(AppFonts.typewriter(14));g.setColor(AppColors.INK);
        g.drawString("Recent pages",RECENT_X,top+RECENT_GAP+11);
        Font date=AppFonts.typewriter(13), notes=AppFonts.typewriter(11);
        for(int i=0;i<recent.size();i++) {
            DiaryDay day=recent.get(i);
            int baseline=top+RECENT_GAP+29+i*RECENT_LINE+13;
            String when=DAY.format(day.date());
            g.setFont(date);g.setColor(AppColors.INK);g.drawString(when,RECENT_X,baseline);
            int after=RECENT_X+g.getFontMetrics().stringWidth(when)+9;
            g.setFont(notes);g.setColor(AppColors.LIGHT_BROWN);
            g.drawString("· "+day.count()+(day.count()==1?" note":" notes"),after,baseline);
        }
        g.dispose();
    }

    private static void centered(Graphics2D g,String text,Font font,Color color,int middle,int baseline) {
        g.setFont(font);g.setColor(color);
        g.drawString(text,middle-g.getFontMetrics().stringWidth(text)/2f,baseline);
    }
}
