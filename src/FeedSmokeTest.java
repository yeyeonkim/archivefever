import archivefever.mock.DemoBooks;
import archivefever.mock.DemoSocial;
import archivefever.model.DiaryEntry;
import archivefever.model.DiaryPage;
import archivefever.model.Notice;
import archivefever.model.Stamp;
import archivefever.ui.navigation.AppShell;
import archivefever.ui.navigation.Destination;
import archivefever.ui.screens.FriendPanel;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;

/** The friends' diary on demo data: pages, turning, stamps, comments and hiding. */
public class FeedSmokeTest {
    public static void main(String[] args) throws Exception {
        DemoSocial demo=new DemoSocial(0,DemoBooks.load());
        DiaryPage today=demo.feed(null);
        check(today.entries().size()>=2,"demo today has entries");
        check(today.newer()==null && today.older()!=null,"today links only to the past");
        check(today.members().get(0).handle().equals("@sujin"),"the user leads the member row");
        DiaryPage older=demo.feed(today.older());
        check(older.newer().equals(today.date()),"older page links back");
        check(older.older()!=null && older.date().minusDays(1).isAfter(older.older()),"an empty day is skipped");
        check(older.entries().stream().anyMatch(entry->entry.mine() && entry.hidden()),"the user sees their hidden sentence");

        long first=today.entries().get(0).passageId();
        check(today.entries().get(0).hasClip() && demo.clip(first).getWidth()>0,"the demo clip loads");
        demo.stamp(first,Stamp.WOW);
        check(demo.feed(null).entries().get(0).myStamp()==Stamp.WOW,"stamp shows as mine");
        demo.unstamp(first);
        check(demo.feed(null).entries().get(0).myStamp()==null,"stamp taken back");
        demo.comment(first,"  한 줄   남김 ");
        DiaryEntry commented=demo.feed(null).entries().get(0);
        check(commented.comments().get(commented.comments().size()-1).text().equals("한 줄 남김"),"comment is one tidy line");
        fails(()->demo.comment(first,"가".repeat(61)),"a long comment is refused");
        fails(()->demo.setHidden(first,true),"a friend's sentence cannot be hidden");

        long mine=older.entries().stream().filter(DiaryEntry::mine).findFirst().orElseThrow().passageId();
        demo.setHidden(mine,false);
        check(!demo.feed(older.date()).entries().stream().filter(DiaryEntry::mine).findFirst().orElseThrow().hidden(),
                "shared again");
        check(!demo.feedDays(YearMonth.from(today.date())).isEmpty() && demo.recentPages().get(0).date().equals(today.date()),
                "calendar and recent pages");
        check(new Notice("1",Notice.Kind.PASSAGE_STAMPED,"a","@a","",null,Notice.State.NONE).message()
                .equals(" stamped your sentence."),"stamp notice copy");
        check(new Notice("2",Notice.Kind.PASSAGE_COMMENTED,"a","@a","",null,Notice.State.NONE).message()
                .equals(" wrote a line on your sentence."),"comment notice copy");
        demo.failNextRequest();
        fails(()->demo.feed(null),"a failure reaches the screen");
        diaryScreen();
        System.out.println("FeedSmokeTest passed");
        System.exit(0);
    }

    private static AppShell app;

    /** The friend tab through real Swing components: the diary first, the friend list one link away. */
    private static void diaryScreen() throws Exception {
        AtomicInteger pageSounds=new AtomicInteger();
        edt(()->{
            app=new AppShell(()->{},()->{},()->{},pageSounds::incrementAndGet);
            JFrame frame=new JFrame();frame.setContentPane(app);frame.pack();
            app.setSize(412,917);app.doLayout();
            ((JButton)named(app,"카카오 로그인")).doClick(0);
            app.navigate(Destination.FRIEND);
            return true;
        });
        LocalDate today=LocalDate.now(ZoneId.of("Asia/Seoul"));
        waitFor("today's page",()->today.equals(panel().diaryDateForTest()));
        check(edt(()->named(app,"다음 날짜")==null && named(app,"이전 날짜")!=null),"today links only to the past");
        snapshot("diary.png");

        click("친구 목록");waitFor("friend list",()->named(app,"@jinlims2 선택")!=null);
        check(edt(()->panel().diaryDateForTest()==null),"the list replaces the diary");
        click("뒤로가기");waitFor("back to the diary",()->today.equals(panel().diaryDateForTest()));

        click("이전 날짜");waitFor("an older page",()->today.minusDays(1).equals(panel().diaryDateForTest()));
        check(edt(()->named(app,"다음 날짜")!=null),"an older page links back to newer");
        click("이전 날짜");waitFor("an empty day skipped",()->today.minusDays(3).equals(panel().diaryDateForTest()));
        click("다음 날짜");waitFor("newer again",()->today.minusDays(1).equals(panel().diaryDateForTest()));
        check(pageSounds.get()==3,"each date link plays one page sound");
        snapshot("diary-older.png");

        // Stamps, on yesterday's page: the friend's sentence is the second one.
        DemoSocial shell=edt(()->app.demoSocial());
        LocalDate yesterday=today.minusDays(1);
        click("도장 찍기 1");waitFor("the tray",()->named(app,"WOW")!=null);
        snapshot("diary-tray.png");
        click("WOW");
        waitFor("stamp pressed",()->named(app,"내 도장 1")!=null && !panel().isDiaryBusyForTest());
        check(shell.feed(yesterday).entries().get(1).myStamp()==Stamp.WOW,"the tray stamps");
        check(edt(()->yesterday.equals(panel().diaryDateForTest())),"stamping stays on the page");
        click("내 도장 1");waitFor("the tray again",()->named(app,"LAUGH")!=null);
        click("LAUGH");
        waitFor("stamp changed",()->!panel().isDiaryBusyForTest() && named(app,"내 도장 1")!=null);
        check(shell.feed(yesterday).entries().get(1).myStamp()==Stamp.LAUGH,"another stamp replaces it");
        click("내 도장 1");click("LAUGH");
        waitFor("stamp lifted",()->named(app,"내 도장 1")==null && !panel().isDiaryBusyForTest());
        check(shell.feed(yesterday).entries().get(1).myStamp()==null,"pressing yours again lifts it");

        // A line under the friend's sentence.
        click("한 줄 쓰기 1");waitFor("the line box",()->named(app,"한 줄 입력")!=null);
        String typed=edt(()->{JTextField box=(JTextField)named(app,"한 줄 입력");box.setText("가".repeat(70));return box.getText();});
        check(typed.length()==60,"typing stops at 60 letters");
        String joined=edt(()->{JTextField box=(JTextField)named(app,"한 줄 입력");box.setText("좋다\n정말");return box.getText();});
        check(joined.equals("좋다 정말"),"a line break becomes a space");
        snapshot("diary-line.png");
        edt(()->{((JTextField)named(app,"한 줄 입력")).postActionEvent();return true;});
        waitFor("line posted",()->named(app,"한 줄 입력")==null && !panel().isDiaryBusyForTest());
        check(lastComment(shell,yesterday).equals("@sujin 좋다 정말"),"the line is posted");
        click("한 줄 쓰기 1");waitFor("the line box again",()->named(app,"한 줄 입력")!=null);
        edt(()->{((JTextField)named(app,"한 줄 입력")).setText("두 번째");shell.failNextRequest();
            ((JTextField)named(app,"한 줄 입력")).postActionEvent();return true;});
        waitFor("post failed",()->!panel().isDiaryBusyForTest());
        check(edt(()->named(app,"한 줄 입력") instanceof JTextField box && box.getText().equals("두 번째")),"a refused line stays to fix");
        check(lastComment(shell,yesterday).equals("@sujin 좋다 정말"),"nothing posted on failure");
        edt(()->{JTextField box=(JTextField)named(app,"한 줄 입력");
            box.getActionMap().get(box.getInputMap().get(KeyStroke.getKeyStroke("ESCAPE"))).actionPerformed(null);return true;});
        check(edt(()->named(app,"한 줄 입력")==null && named(app,"한 줄 쓰기 1")!=null),"Esc puts the box away");

        // The user's own sentence, kept from friends: share it again, fail to hide it, then hide it.
        check(edt(()->named(app,"공유하기 글 0")!=null && named(app,"숨기기 글 1")==null),"only the user's sentence can be hidden");
        click("공유하기 글 0");
        waitFor("shared again",()->named(app,"숨기기 글 0")!=null && !panel().isDiaryBusyForTest());
        check(!shell.feed(yesterday).entries().get(0).hidden(),"sharing reaches the server");
        edt(()->{shell.failNextRequest();return true;});
        click("숨기기 글 0");
        check(edt(()->named(app,"공유하기 글 0")!=null),"the page changes before the answer");
        waitFor("rolled back",()->!panel().isDiaryBusyForTest() && named(app,"숨기기 글 0")!=null);
        check(!shell.feed(yesterday).entries().get(0).hidden(),"a failed hide leaves it shared");
        click("다시 시도");
        waitFor("hidden on retry",()->!panel().isDiaryBusyForTest() && named(app,"공유하기 글 0")!=null);
        check(shell.feed(yesterday).entries().get(0).hidden(),"retrying hides it");
        snapshot("diary-hidden.png");

        // The calendar: a day with sentences opens, an empty or future day does not, and so do the recent pages.
        LocalDate threeAgo=today.minusDays(3);
        click("달력 열기");
        waitFor("the calendar",()->named(app,"달력 닫기")!=null && named(app,"친구 목록")==null && !panel().isDiaryBusyForTest());
        if(!YearMonth.from(threeAgo).equals(YearMonth.from(yesterday))) {
            click("이전 달");waitFor("the month before",()->named(app,"날짜 "+threeAgo)!=null);
        }
        check(edt(()->named(app,"날짜 "+threeAgo)!=null && named(app,"날짜 "+today.minusDays(2))==null),"only days with sentences open");
        check(edt(()->named(app,"날짜 "+today.plusDays(1))==null),"a future day does not open");
        if(YearMonth.from(threeAgo).equals(YearMonth.from(today)))check(edt(()->named(app,"다음 달")==null),"no month after this one");
        snapshot("diary-calendar.png");
        click("날짜 "+threeAgo);
        waitFor("the picked day",()->threeAgo.equals(panel().diaryDateForTest()) && named(app,"달력 닫기")==null);
        check(edt(()->named(app,"친구 목록")!=null),"the header is back");
        click("달력 열기");click("달력 닫기");
        waitFor("closed on the same day",()->named(app,"달력 닫기")==null && threeAgo.equals(panel().diaryDateForTest()));
        click("달력 열기");click("최근 페이지 0");
        waitFor("the newest recent page",()->today.equals(panel().diaryDateForTest()) && named(app,"달력 닫기")==null);

        // Turning by hand: to the left goes back a day, a short drag falls back, and nothing comes after today.
        int beforeDrag=pageSounds.get();
        edt(()->{panel().dragDiaryForTest(-40,true);return true;});
        waitFor("a short drag falls back",()->!panel().isDiaryTurningForTest());
        check(edt(()->today.equals(panel().diaryDateForTest())),"a short drag stays on the day");
        check(pageSounds.get()==beforeDrag+1,"a short drag sounds once when the page lifts");
        edt(()->{panel().dragDiaryForTest(-130,false);return true;});
        check(edt(()->panel().isDiaryTurningForTest()),"the page lifts");
        check(pageSounds.get()==beforeDrag+2,"the turn sounds before the page is released");
        snapshot("diary-turning.png");
        edt(()->{panel().letGoDiaryForTest();return true;});
        waitFor("turned back a day",()->yesterday.equals(panel().diaryDateForTest()) && !panel().isDiaryTurningForTest());
        edt(()->{panel().dragDiaryForTest(150,false);return true;});
        snapshot("diary-turning-forward.png");
        edt(()->{panel().letGoDiaryForTest();return true;});
        waitFor("turned forward to today",()->today.equals(panel().diaryDateForTest()) && !panel().isDiaryTurningForTest());
        edt(()->{panel().dragDiaryForTest(200,true);return true;});
        check(edt(()->!panel().isDiaryTurningForTest() && today.equals(panel().diaryDateForTest())),"no page after today");
        check(pageSounds.get()==beforeDrag+3,"each lifted page sounds once, including the cancelled turn");

        DemoSocial alone=new DemoSocial(0,DemoBooks.load());
        for(String friend:new String[]{"kimyeyeon","seominji","munsujin","parkgwanjun"})alone.removeFriend(friend);
        edt(()->{panel().setSocial(alone);panel().reload();return true;});
        waitFor("a friendless diary",()->today.equals(panel().diaryDateForTest()) && named(app,"친구 찾기")!=null);
        snapshot("diary-alone.png");
        click("친구 찾기");waitFor("friend search",()->named(app,"친구 검색어")!=null);
    }

    private static String lastComment(DemoSocial demo,LocalDate day) throws IOException {
        var comments=demo.feed(day).entries().get(1).comments();
        var last=comments.get(comments.size()-1);
        return last.authorHandle()+" "+last.text();
    }

    private static FriendPanel panel() {return find(app,FriendPanel.class);}

    private static void snapshot(String name) throws Exception {
        waitFor("idle",()->!panel().isDiaryBusyForTest());
        // The pictures of picked lines come after the page.
        Thread.sleep(800);
        BufferedImage shot=edt(()->{
            BufferedImage image=new BufferedImage(412,917,BufferedImage.TYPE_INT_RGB);
            Graphics2D g=image.createGraphics();app.printAll(g);g.dispose();return image;
        });
        File out=new File("build/smoke/"+name);out.getParentFile().mkdirs();ImageIO.write(shot,"png",out);
    }

    private static void click(String name) throws Exception {
        waitFor(name,()->named(app,name)!=null);
        edt(()->{((AbstractButton)named(app,name)).doClick(0);return true;});
    }

    private static Component named(Container parent,String name) {
        for(Component child:parent.getComponents()) {
            if(!child.isVisible())continue;
            if(child.getAccessibleContext()!=null && name.equals(child.getAccessibleContext().getAccessibleName()))return child;
            if(child instanceof Container container) {Component found=named(container,name);if(found!=null)return found;}
        }
        return null;
    }

    private static <T> T find(Container parent,Class<T> type) {
        for(Component child:parent.getComponents()) {
            if(type.isInstance(child))return type.cast(child);
            if(child instanceof Container container) {T found=find(container,type);if(found!=null)return found;}
        }
        return null;
    }

    private static <T> T edt(Callable<T> call) throws Exception {
        AtomicReference<T> value=new AtomicReference<>();
        AtomicReference<Exception> error=new AtomicReference<>();
        SwingUtilities.invokeAndWait(()->{try{value.set(call.call());}catch(Exception e){error.set(e);}});
        if(error.get()!=null)throw error.get();
        return value.get();
    }

    private static void waitFor(String what,Callable<Boolean> condition) throws Exception {
        long end=System.currentTimeMillis()+5000;
        while(System.currentTimeMillis()<end) {if(edt(condition))return;Thread.sleep(20);}
        throw new AssertionError("Timed out: "+what);
    }

    private interface Call {void run() throws IOException;}

    private static void fails(Call call,String what) {
        try {call.run();}
        catch(IOException expected) {return;}
        throw new AssertionError(what);
    }

    private static void check(boolean ok,String what) {if(!ok)throw new AssertionError(what);}
}
