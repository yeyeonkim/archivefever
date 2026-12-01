package archivefever.social;

import archivefever.model.BookSpine;
import archivefever.model.BookSwap;
import archivefever.model.DiaryDay;
import archivefever.model.DiaryPage;
import archivefever.model.Friend;
import archivefever.model.Notice;
import archivefever.model.ReadingDocument;
import archivefever.model.Stamp;
import archivefever.model.SwapRecord;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * Friends, book swaps and notifications, wherever they are kept: on the server, or in
 * memory when the UI runs on demo data. Every call blocks, so call it off the event
 * thread; a failure's message is short enough to show as it is.
 */
public interface Social {
    /** The user's friends when the query is blank; otherwise the users the query finds. */
    List<Friend> friends(String query) throws IOException;

    Friend requestFriend(String id) throws IOException;

    Friend confirmRequest(String id) throws IOException;

    Friend declineRequest(String id) throws IOException;

    Friend removeFriend(String id) throws IOException;

    /** A friend's shelf. */
    List<BookSpine> library(String friendId) throws IOException;

    /** The friend's books a swap can be asked for: those the user has too. */
    List<BookSpine> swappable(String friendId) throws IOException;

    /**
     * The swaps the user is reading, those they asked for that still wait for an answer, and
     * those that ended when a friendship did, whose records are kept.
     */
    List<BookSwap> swaps() throws IOException;

    BookSwap requestSwap(String friendId,BookSpine book) throws IOException;

    /**
     * What the reading page of a swap shows: as it is now for one being read, and as it
     * stood when the friendship ended for one that is over. A waiting swap has none.
     */
    SwapRecord record(BookSwap swap) throws IOException;

    /** Newest first. */
    List<Notice> notices() throws IOException;

    /** Accepts or declines the request a notice is about; returns the notice as it reads afterwards. */
    Notice answer(Notice notice,boolean accept) throws IOException;

    /** One day of the friends' diary; null means today. */
    DiaryPage feed(LocalDate date) throws IOException;

    /** The days of a month with something to read, in order. */
    List<DiaryDay> feedDays(YearMonth month) throws IOException;

    /** The latest days with something to read, newest first. */
    List<DiaryDay> recentPages() throws IOException;

    /** The picture of the lines picked for a sentence; ask only when its entry has one. */
    BufferedImage clip(long passageId) throws IOException;

    /** Presses a stamp on a sentence, replacing the one the user pressed before. */
    void stamp(long passageId,Stamp kind) throws IOException;

    void unstamp(long passageId) throws IOException;

    /** Leaves a one-line comment, up to 60 letters. */
    void comment(long passageId,String text) throws IOException;

    /** Keeps one of the user's own sentences from friends, or shares it again. */
    void setHidden(long passageId,boolean hidden) throws IOException;

    /**
     * The mark store of a record kept from a swap that ended with the friendship: the
     * record can be read, and takes no more marks.
     */
    static ReadingDocument.MarkStore keptRecord() {
        return new ReadingDocument.MarkStore() {
            @Override public void save(int sentence,ReadingDocument.Mark mark) throws IOException {
                throw new IOException("this swap has ended");
            }
            @Override public String closed() {return "끝난 교환독서의 기록이에요. 더 표시하거나 쓸 수 없어요.";}
        };
    }
}
