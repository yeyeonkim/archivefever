package archivefever.social;

import archivefever.api.ApiClient;
import archivefever.api.Json;
import archivefever.api.LibraryApi;
import archivefever.model.BookSpine;
import archivefever.model.BookSwap;
import archivefever.model.DiaryComment;
import archivefever.model.DiaryDay;
import archivefever.model.DiaryEntry;
import archivefever.model.DiaryMember;
import archivefever.model.DiaryPage;
import archivefever.model.Friend;
import archivefever.model.Notice;
import archivefever.model.PassagePage;
import archivefever.model.ReadingDocument;
import archivefever.model.Stamp;
import archivefever.model.StampCount;
import archivefever.model.SwapRecord;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;

/**
 * Friends, book swaps and notifications on the server. Other users are named by their
 * handle; a {@link Friend}'s id is the handle without the "@".
 */
public final class ServerSocial implements Social {
    private static final String EMPTY_RECORD="아직 두 사람이 수집한 문장이 없어요.\n책장에서 책을 누르고 scan으로 문장을 모으면\n여기에 함께 보여요.";
    private final ApiClient client;
    private final LibraryApi library;
    /** Spines and covers by address: a picture of a book does not change, and each is a request. */
    private final Map<String,BufferedImage> pictures=new ConcurrentHashMap<>();

    public ServerSocial(ApiClient client,LibraryApi library) {this.client=client;this.library=library;}

    private interface Call<T> {T run() throws IOException;}

    /** Runs a request, putting a refusal or a failure into words the screens can show. */
    private static <T> T ask(Call<T> call) throws IOException {
        try {return call.run();}
        catch(ApiClient.Refused refused) {throw new IOException(reason(refused.code()),refused);}
        catch(IOException | RuntimeException failed) {throw new IOException("request failed",failed);}
    }

    private static String reason(String code) {
        return switch(code) {
            case "NOT_SIGNED_IN"->"please sign in again";
            case "USER_NOT_FOUND"->"user not found";
            case "SELF"->"that is you";
            case "ALREADY_FRIENDS"->"already friends";
            case "ALREADY_REQUESTED"->"request already sent";
            case "REQUEST_WAITING"->"they already asked you";
            case "NO_REQUEST"->"request not found";
            case "NOT_FRIENDS"->"not friends any more";
            case "NOT_COMMON","BOOK_MISSING"->"you both need this book";
            case "ALREADY_SWAPPING"->"already swapping this book";
            case "ALREADY_ANSWERED"->"already answered";
            case "NOT_ACTIVE","SWAP_NOT_FOUND"->"this swap is closed";
            case "PASSAGE_NOT_FOUND"->"this sentence is not shared";
            case "INVALID_COMMENT"->"one line, up to 60 letters";
            default->"request failed";
        };
    }

    private static String encoded(String text) {return URLEncoder.encode(text,StandardCharsets.UTF_8);}

    @Override public List<Friend> friends(String query) throws IOException {
        String text=query==null?"":query.strip();
        return ask(()->{
            Object people=client.get(text.isEmpty()?"/api/friends":"/api/users?query="+encoded(text));
            List<Friend> friends=new ArrayList<>();
            for(Object person:Json.list(people))friends.add(friend(person));
            return friends;
        });
    }

    @Override public Friend requestFriend(String id) throws IOException {
        return ask(()->friend(client.post("/api/friends/"+encoded(id)+"/request")));
    }

    @Override public Friend confirmRequest(String id) throws IOException {
        return ask(()->friend(client.post("/api/friends/"+encoded(id)+"/accept")));
    }

    @Override public Friend declineRequest(String id) throws IOException {
        return ask(()->friend(client.post("/api/friends/"+encoded(id)+"/decline")));
    }

    @Override public Friend removeFriend(String id) throws IOException {
        return ask(()->friend(client.delete("/api/friends/"+encoded(id))));
    }

    @Override public List<BookSpine> library(String friendId) throws IOException {
        return ask(()->spines("/api/friends/"+encoded(friendId)+"/books"));
    }

    @Override public List<BookSpine> swappable(String friendId) throws IOException {
        return ask(()->spines("/api/swaps/candidates?friend="+encoded(friendId)));
    }

    @Override public List<BookSwap> swaps() throws IOException {
        return ask(()->{
            List<BookSwap> swaps=new ArrayList<>();
            for(Object swap:Json.list(client.get("/api/swaps")))swaps.add(swap(swap));
            return swaps;
        });
    }

    @Override public BookSwap requestSwap(String friendId,BookSpine book) throws IOException {
        return ask(()->swap(client.post("/api/swaps",
                "{\"friend\":"+Json.quote(friendId)+",\"isbn13\":"+Json.quote(book.id())+"}")));
    }

    @Override public List<Notice> notices() throws IOException {
        return ask(()->{
            List<Notice> notices=new ArrayList<>();
            for(Object notice:Json.list(client.get("/api/notifications")))notices.add(notice(notice));
            return notices;
        });
    }

    @Override public Notice answer(Notice notice,boolean accept) throws IOException {
        String answer=accept?"/accept":"/decline";
        ask(()->client.post(notice.kind()==Notice.Kind.SWAP_REQUEST?"/api/swaps/"+encoded(notice.swapId())+answer
                :"/api/friends/"+encoded(notice.userId())+answer));
        return notice.withState(accept?Notice.State.CONFIRMED:Notice.State.DECLINED);
    }

    @Override public SwapRecord record(BookSwap swap) throws IOException {
        return ask(()->record(swap.id(),swap.ended(),client.get("/api/swaps/"+encoded(swap.id())+"/records")));
    }

    /**
     * Lays both readers' passages out as one text, each under a line saying its page and
     * whose it is, and ties the marks to the sentences of that text: the user's own as the
     * document's marks, kept on the server as they are made, the friend's memos as comments.
     * @param kept whether this is the record of a swap that has ended, which takes no more marks
     */
    private SwapRecord record(String swapId,boolean kept,Object records) {
        String me="@"+Json.string(Json.field(records,"me"),"handle");
        List<PassagePage.Passage> passages=new ArrayList<>();
        for(Object passage:Json.list(Json.field(records,"passages"))) {
            Integer page=Json.field(passage,"page") instanceof Number number?number.intValue():null;
            passages.add(new PassagePage.Passage(((Number)Json.field(passage,"id")).longValue(),page,
                    (page==null?"":"p."+page+" · ")+"@"+Json.string(passage,"by"),Json.string(passage,"text")));
        }
        PassagePage page=new PassagePage(passages);
        Map<Integer,ReadingDocument.Mark> mine=new HashMap<>();
        Map<Integer,List<String>> theirs=new TreeMap<>();
        for(Object note:Json.list(Json.field(records,"notes"))) {
            Integer at=page.sentenceAt(((Number)Json.field(note,"passageId")).longValue(),Json.integer(note,"sentence"));
            String words=Json.string(note,"text")==null?"":Json.string(note,"text");
            boolean own=Boolean.TRUE.equals(Json.field(note,"mine"));
            if(own && at!=null)mine.put(at,new ReadingDocument.Mark(Boolean.TRUE.equals(Json.field(note,"underlined")),
                    Boolean.TRUE.equals(Json.field(note,"highlighted")),!words.isEmpty(),words));
            // A memo whose sentence cannot be found any more is still shown, below the others.
            else if(!words.isEmpty())theirs.computeIfAbsent(at==null?Integer.MAX_VALUE:at,key->new ArrayList<>())
                    .add("@"+Json.string(note,"by")+" : "+words);
        }
        List<String> comments=new ArrayList<>();
        theirs.values().forEach(comments::addAll);
        ReadingDocument.MarkStore store=kept?Social.keptRecord():(sentence,mark)->{
            PassagePage.Passage passage=page.passageOf(sentence);
            if(passage==null)throw new IOException("no passage here");
            ask(()->{
                client.postForNothing("/api/swaps/"+encoded(swapId)+"/notes","{\"passageId\":"+passage.id()
                        +",\"sentence\":"+page.placeIn(sentence)+",\"underlined\":"+mark.underlined()
                        +",\"highlighted\":"+mark.highlighted()+",\"text\":"+Json.quote(mark.note())+"}");
                return null;
            });
        };
        return new SwapRecord(new ReadingDocument("swap-"+swapId,page.text(),mine,store),comments,me,EMPTY_RECORD);
    }

    @Override public DiaryPage feed(LocalDate date) throws IOException {
        return ask(()->page(client.get(date==null?"/api/feed":"/api/feed?date="+date)));
    }

    @Override public List<DiaryDay> feedDays(YearMonth month) throws IOException {
        return ask(()->days(client.get("/api/feed/days?month="+month)));
    }

    @Override public List<DiaryDay> recentPages() throws IOException {
        return ask(()->days(client.get("/api/feed/recent?limit=4")));
    }

    /** Kept with the covers: the picture of a sentence never changes, only who may see it. */
    @Override public BufferedImage clip(long passageId) throws IOException {
        String path="/api/feed/passages/"+passageId+"/clip";
        BufferedImage known=pictures.get(path);
        if(known!=null)return known;
        BufferedImage loaded=ask(()->ImageIO.read(new ByteArrayInputStream(client.getBytes(path))));
        if(loaded==null)throw new IOException("request failed");
        pictures.put(path,loaded);
        return loaded;
    }

    @Override public void stamp(long passageId,Stamp kind) throws IOException {
        ask(()->{client.putForNothing(sentence(passageId)+"/stamp","{\"kind\":"+Json.quote(kind.name())+"}");return null;});
    }

    @Override public void unstamp(long passageId) throws IOException {
        ask(()->{client.deleteForNothing(sentence(passageId)+"/stamp");return null;});
    }

    @Override public void comment(long passageId,String text) throws IOException {
        ask(()->{client.postForNothing(sentence(passageId)+"/comments","{\"text\":"+Json.quote(text)+"}");return null;});
    }

    @Override public void setHidden(long passageId,boolean hidden) throws IOException {
        ask(()->{client.putForNothing(sentence(passageId)+"/hidden","{\"hidden\":"+hidden+"}");return null;});
    }

    private static String sentence(long passageId) {return "/api/feed/passages/"+passageId;}

    /** The server puts the viewer first on the member row, which tells which sentences are the user's own. */
    private static DiaryPage page(Object page) {
        List<DiaryMember> members=new ArrayList<>();
        for(Object member:Json.list(Json.field(page,"members")))
            members.add(new DiaryMember("@"+Json.string(member,"handle"),Json.string(member,"name"),
                    Boolean.TRUE.equals(Json.field(member,"wrote"))));
        String me=members.isEmpty()?null:members.get(0).handle();
        List<DiaryEntry> entries=new ArrayList<>();
        for(Object entry:Json.list(Json.field(page,"entries")))entries.add(entry(entry,me));
        return new DiaryPage(date(page,"date"),date(page,"newer"),date(page,"older"),members,entries);
    }

    private static DiaryEntry entry(Object entry,String me) {
        Object author=Json.field(entry,"author");
        String handle="@"+Json.string(author,"handle");
        List<StampCount> stamps=new ArrayList<>();
        for(Object stamp:Json.list(Json.field(entry,"stamps")))
            stamps.add(new StampCount(Stamp.valueOf(Json.string(stamp,"kind")),Json.integer(stamp,"count"),
                    Boolean.TRUE.equals(Json.field(stamp,"mine"))));
        List<DiaryComment> comments=new ArrayList<>();
        for(Object comment:Json.list(Json.field(entry,"comments")))
            comments.add(new DiaryComment("@"+Json.string(Json.field(comment,"author"),"handle"),
                    Json.string(comment,"text"),instant(comment)));
        return new DiaryEntry(((Number)Json.field(entry,"passageId")).longValue(),handle,Json.string(author,"name"),
                handle.equals(me),Json.string(Json.field(entry,"book"),"title"),
                Json.field(entry,"page") instanceof Number number?number.intValue():null,Json.string(entry,"text"),
                Boolean.TRUE.equals(Json.field(entry,"hasClip")),Boolean.TRUE.equals(Json.field(entry,"hidden")),
                instant(entry),stamps,comments);
    }

    private static List<DiaryDay> days(Object days) {
        List<DiaryDay> found=new ArrayList<>();
        for(Object day:Json.list(days))found.add(new DiaryDay(date(day,"date"),Json.integer(day,"count")));
        return found;
    }

    private static LocalDate date(Object object,String field) {
        String text=Json.string(object,field);
        return text==null?null:LocalDate.parse(text);
    }

    private static Instant instant(Object object) {
        String text=Json.string(object,"createdAt");
        return text==null?null:Instant.parse(text);
    }

    private List<BookSpine> spines(String path) throws IOException {
        List<BookSpine> spines=new ArrayList<>();
        for(LibraryApi.ShelfBook book:library.shelf(path))
            spines.add(new BookSpine(book.isbn13(),book.title(),picture(book.spineUrl()),
                    Math.max(1,Math.min(355,book.spineWidth()))));
        return spines;
    }

    private BufferedImage picture(String path) throws IOException {
        BufferedImage known=pictures.get(path);
        if(known!=null)return known;
        BufferedImage loaded=library.image(path);
        pictures.put(path,loaded);
        return loaded;
    }

    private static Friend friend(Object person) {
        String handle=Json.string(person,"handle");
        return new Friend(handle,Json.string(person,"name"),"@"+handle,Friend.Status.valueOf(Json.string(person,"status")));
    }

    private BookSwap swap(Object swap) throws IOException {
        Object partner=Json.field(swap,"partner"),book=Json.field(swap,"book");
        String handle=Json.string(partner,"handle");
        return new BookSwap(Long.toString(((Number)Json.field(swap,"id")).longValue()),handle,"@"+handle,
                Json.string(book,"title"),Json.string(book,"author"),picture(Json.string(book,"coverUrl")),
                switch(Json.string(swap,"status")) {
                    case "PENDING"->BookSwap.Stage.WAITING;
                    case "ENDED"->BookSwap.Stage.ENDED;
                    default->BookSwap.Stage.READING;
                });
    }

    private static Notice notice(Object notice) {
        Object from=Json.field(notice,"from"),book=Json.field(notice,"book"),swap=Json.field(notice,"swapId");
        String handle=Json.string(from,"handle"),state=Json.string(notice,"state");
        return new Notice(Long.toString(((Number)Json.field(notice,"id")).longValue()),
                Notice.Kind.valueOf(Json.string(notice,"kind")),handle,"@"+handle,
                book==null?"":Json.string(book,"title"),
                swap instanceof Number number?Long.toString(number.longValue()):null,
                state==null?Notice.State.NONE:switch(state) {
                    case "ACCEPTED"->Notice.State.CONFIRMED;
                    case "DECLINED"->Notice.State.DECLINED;
                    default->Notice.State.PENDING;
                });
    }
}
