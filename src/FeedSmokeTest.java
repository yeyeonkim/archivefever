import archivefever.mock.DemoBooks;
import archivefever.mock.DemoSocial;
import archivefever.model.DiaryEntry;
import archivefever.model.DiaryPage;
import archivefever.model.Notice;
import archivefever.model.Stamp;
import java.io.IOException;
import java.time.YearMonth;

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
        System.out.println("FeedSmokeTest passed");
        System.exit(0);
    }

    private interface Call {void run() throws IOException;}

    private static void fails(Call call,String what) {
        try {call.run();}
        catch(IOException expected) {return;}
        throw new AssertionError(what);
    }

    private static void check(boolean ok,String what) {if(!ok)throw new AssertionError(what);}
}
