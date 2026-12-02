package archivefever.mock;

import archivefever.model.BookSpine;
import archivefever.model.BookSwap;
import archivefever.model.DiaryComment;
import archivefever.model.DiaryDay;
import archivefever.model.DiaryEntry;
import archivefever.model.DiaryMember;
import archivefever.model.DiaryPage;
import archivefever.model.Friend;
import archivefever.model.Notice;
import archivefever.model.ReadingDocument;
import archivefever.model.Stamp;
import archivefever.model.StampCount;
import archivefever.model.SwapRecord;
import archivefever.social.Social;
import archivefever.ui.theme.AppTheme;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.time.*;
import java.util.*;
import java.util.function.Predicate;

/** Development-only in-memory data, used while the UI runs without a server. */
public final class DemoSocial implements Social {
    /** The demo user whose friend request appears in the notification popup. */
    public static final String REQUESTER_ID="yeyeon";
    /** The demo friend whose book swap request appears in the notification popup. */
    public static final String SWAP_REQUESTER_ID="seominji";
    private static final String DEV_PASSAGE="개발용 본문입니다. 실제 책 내용은 서버 연동 후 표시됩니다. 필기구로 이 문장에 밑줄과 메모를 남겨 보세요.";
    private static final String ME="@sujin";
    private final long latencyMillis;
    private final Map<String,Friend> friends=new LinkedHashMap<>();
    private final Map<String,List<BookSpine>> libraries=new HashMap<>();
    private final Map<String,BookSwap> swaps=new LinkedHashMap<>();
    private final Map<String,List<SwapRecord.Comment>> comments=new HashMap<>();
    private final Map<String,String> requestResults=new HashMap<>();
    /** Oldest first; shown newest first. */
    private final List<Notice> notices=new ArrayList<>();
    /** The book of the demo swap request, or null when the demo has too few books for one. */
    private final BookSpine requestedBook;
    private boolean failNext;
    private static final ZoneId ZONE=ZoneId.of("Asia/Seoul");
    private static final int MAX_COMMENT=60;
    /** The friends' diary, by passage id in the order collected. */
    private final Map<Long,DemoPassage> diary=new LinkedHashMap<>();

    /** A sentence on the demo diary, as the server keeps it; stamps are by handle. */
    private static final class DemoPassage {
        final long id;
        final String handle,name,book,text;
        final Integer page;
        final boolean hasClip;
        final Instant at;
        boolean hidden;
        final Map<String,Stamp> stamps=new LinkedHashMap<>();
        final List<DiaryComment> comments=new ArrayList<>();

        DemoPassage(long id,String handle,String name,String book,Integer page,String text,boolean hasClip,Instant at) {
            this.id=id;this.handle=handle;this.name=name;this.book=book;this.page=page;this.text=text;
            this.hasClip=hasClip;this.at=at;
        }

        LocalDate day() {return at.atZone(ZONE).toLocalDate();}
    }

    public DemoSocial(long latencyMillis,List<BookSpine> books) {
        this.latencyMillis=latencyMillis;
        addDemoFriend("kimyeyeon","@jinlims2",Friend.Status.ADDED,slice(books,0,3));
        addDemoFriend(SWAP_REQUESTER_ID,"@mminzza",Friend.Status.ADDED,slice(books,3,6));
        addDemoFriend("munsujin","@sujin05",Friend.Status.ADDED,slice(books,1,4));
        addDemoFriend("parkgwanjun","@gwanjun02",Friend.Status.ADDED,List.of());
        addDemoFriend("leehaneul","@haneul",Friend.Status.NONE,slice(books,0,2));
        addDemoFriend("choidohyun","@dohyun",Friend.Status.NONE,List.of());
        addDemoFriend(REQUESTER_ID,"@yeyeon",Friend.Status.INCOMING,slice(books,2,5));
        addDemoSwap(new BookSwap("swap-archive-fever","kimyeyeon","@jinlim","Archive Fever",
                "jacques Derrda",AppTheme.image("images/social/cover-archive-fever.png"),BookSwap.Stage.READING),List.of());
        addDemoSwap(new BookSwap("swap-human-acts","munsujin","@sujin","소년이 온다","한강",
                AppTheme.image("images/social/cover-human-acts.png"),BookSwap.Stage.READING),
                List.of(new SwapRecord.Comment(0,"@jinlim : 마침표만으로 작가의 의도를 선명하게 표현할 수 있다는게 인상깊었어.")));
        addDemoSwap(new BookSwap("swap-stranger",SWAP_REQUESTER_ID,"@mminzza","이방인","알베르 카뮈",
                AppTheme.image("images/social/cover-stranger.png"),BookSwap.Stage.READING),List.of());
        requestedBook=books.size()>4?books.get(4):null;
        if(requestedBook!=null)notices.add(new Notice("notice-swap",Notice.Kind.SWAP_REQUEST,SWAP_REQUESTER_ID,"@mminzza",
                requestedBook.title(),requestedSwapId(),Notice.State.PENDING));
        addDemoDiary();
        notices.add(new Notice("notice-friend",Notice.Kind.FRIEND_REQUEST,REQUESTER_ID,"@yeyeon","",null,Notice.State.PENDING));
    }

    /** Today two friends' sentences, as on the Figma page; earlier ones to turn back to, and one of the user's kept hidden. */
    private void addDemoDiary() {
        LocalDate today=LocalDate.now(ZONE);
        DemoPassage stranger=addDemoPassage("@jinlims2","kimyeyeon","이방인",37,
                "오늘 엄마가 죽었다. 아니 어쩌면 어제였는지도 모르겠다.",true,earlierToday(12));
        stranger.stamps.put("@gwanjun02",Stamp.INK_HEART);
        stranger.stamps.put("@mminzza",Stamp.WOW);
        stranger.comments.add(new DiaryComment("@mminzza","첫 문장부터 서늘하다",at(earlierToday(8))));
        stranger.comments.add(new DiaryComment("@gwanjun02","나도 이 줄 밑줄 쳤어",at(earlierToday(3))));
        addDemoPassage("@gwanjun02","parkgwanjun","아카이브 열병",12,
                "아카이브는 과거의 것이 아니라 미래에 대한 물음이다.",false,earlierToday(65))
                .stamps.put("@jinlims2",Stamp.LAUGH);
        addDemoPassage(ME,"sujin","시지프 신화",88,"산정을 향한 투쟁 그 자체가 인간의 마음을 채우기에 충분하다.",false,
                today.minusDays(1).atTime(23,0)).hidden=true;
        addDemoPassage("@mminzza",SWAP_REQUESTER_ID,"페스트",151,"이 모든 일에서 중요한 것은 성실성이에요.",false,
                today.minusDays(1).atTime(20,15));
        addDemoPassage("@sujin05","munsujin","소년이 온다",17,"네가 죽은 뒤 장례식을 치르지 못해, 내 삶이 장례식이 되었다.",false,
                today.minusDays(3).atTime(14,30));
    }

    private static Instant at(LocalDateTime time) {return time.atZone(ZONE).toInstant();}

    /** That many minutes ago, kept within today so the demo page of today is never empty. */
    private static LocalDateTime earlierToday(int minutes) {
        LocalDateTime now=LocalDateTime.now(ZONE),start=now.toLocalDate().atStartOfDay();
        LocalDateTime wanted=now.minusMinutes(minutes);
        return wanted.isBefore(start)?start.plusSeconds(60-minutes/2):wanted;
    }

    private DemoPassage addDemoPassage(String handle,String name,String book,Integer page,String text,boolean hasClip,
            LocalDateTime time) {
        DemoPassage passage=new DemoPassage(diary.size()+1L,handle,name,book,page,text,hasClip,at(time));
        diary.put(passage.id,passage);
        return passage;
    }

    private static List<BookSpine> slice(List<BookSpine> books,int from,int to) {
        return books.subList(Math.min(from,books.size()),Math.min(to,books.size()));
    }

    private void addDemoFriend(String id,String handle,Friend.Status status,List<BookSpine> books) {
        friends.put(id,new Friend(id,id,handle,status));
        libraries.put(id,List.copyOf(books));
    }

    private void addDemoSwap(BookSwap swap,List<SwapRecord.Comment> notes) {
        swaps.put(swap.id(),swap);comments.put(swap.id(),notes);
    }

    private String requestedSwapId() {return "swap-"+SWAP_REQUESTER_ID+"-"+requestedBook.id();}

    public synchronized void failNextRequest() {failNext=true;}

    @Override public List<Friend> friends(String query) throws IOException {
        pause();
        String keyword=query==null?"":query.strip().toLowerCase(Locale.ROOT);
        synchronized(this) {
            checkFailure();
            return friends.values().stream().filter(friend->keyword.isEmpty()?friend.added()
                    :friend.name().contains(keyword) || friend.handle().toLowerCase(Locale.ROOT).contains(keyword)).toList();
        }
    }

    @Override public Friend requestFriend(String id) throws IOException {
        return changeStatus(id,Friend.Status.NONE,Friend.Status.REQUESTED,"request already sent",null);
    }

    @Override public Friend confirmRequest(String id) throws IOException {
        return changeStatus(id,Friend.Status.INCOMING,Friend.Status.ADDED,"request not found","Confirmed");
    }

    @Override public Friend declineRequest(String id) throws IOException {
        return changeStatus(id,Friend.Status.INCOMING,Friend.Status.NONE,"request not found","Declined");
    }

    /** Null while the incoming request is unanswered. */
    public synchronized String requestResult(String id) {return requestResults.get(id);}

    /** Stands in for the other user approving, since the demo has only one signed-in account. */
    public synchronized void approveRequestForDemo(String id) {
        Friend friend=friends.get(id);
        if(friend==null || friend.status()!=Friend.Status.REQUESTED)return;
        friends.put(id,friend.withStatus(Friend.Status.ADDED));
        notices.add(new Notice("notice-added-"+id,Notice.Kind.FRIEND_ACCEPTED,id,friend.handle(),"",null,Notice.State.NONE));
    }

    /** Stands in for the friend accepting a swap the user asked for. */
    public synchronized void approveSwapForDemo(String id) {
        BookSwap swap=swaps.get(id);
        if(swap==null || !swap.waiting())return;
        swaps.put(id,swap.withStage(BookSwap.Stage.READING));
        notices.add(new Notice("notice-accepted-"+id,Notice.Kind.SWAP_ACCEPTED,swap.friendId(),swap.friendHandle(),
                swap.bookTitle(),id,Notice.State.NONE));
    }

    @Override public Friend removeFriend(String id) throws IOException {
        pause();
        synchronized(this) {
            checkFailure();
            Friend removed=requireFriend(id).withStatus(Friend.Status.NONE);
            friends.put(id,removed);
            // As on the server: a swap still waiting for them is off, and one being read with
            // them is over, its record kept to read.
            swaps.values().removeIf(swap->swap.friendId().equals(id) && swap.waiting());
            swaps.replaceAll((key,swap)->swap.friendId().equals(id)?swap.withStage(BookSwap.Stage.ENDED):swap);
            return removed;
        }
    }

    private Friend changeStatus(String id,Friend.Status expected,Friend.Status next,String error,String result) throws IOException {
        pause();
        synchronized(this) {
            checkFailure();
            Friend friend=requireFriend(id);
            if(friend.status()!=expected)throw new IOException(error);
            Friend changed=friend.withStatus(next);
            friends.put(id,changed);
            if(result!=null)requestResults.put(id,result);
            return changed;
        }
    }

    @Override public List<BookSpine> library(String friendId) throws IOException {
        pause();
        synchronized(this) {
            checkFailure();
            requireFriend(friendId);
            return libraries.get(friendId);
        }
    }

    /** The demo user has every book a friend has, so the friend's whole shelf can be asked for. */
    @Override public List<BookSpine> swappable(String friendId) throws IOException {return library(friendId);}

    @Override public List<BookSwap> swaps() throws IOException {
        pause();
        synchronized(this) {
            checkFailure();
            return List.copyOf(swaps.values());
        }
    }

    /** The swap waits until {@link #approveSwapForDemo} stands in for the friend accepting it. */
    @Override public BookSwap requestSwap(String friendId,BookSpine book) throws IOException {
        pause();
        synchronized(this) {
            checkFailure();
            Friend friend=requireFriend(friendId);
            String id="swap-"+friendId+"-"+book.id();
            if(swaps.containsKey(id))throw new IOException("already swapping this book");
            BookSwap swap=new BookSwap(id,friendId,friend.handle(),book.title(),"",book.image(),BookSwap.Stage.WAITING);
            addDemoSwap(swap,List.of());
            return swap;
        }
    }

    @Override public SwapRecord record(BookSwap swap) throws IOException {
        pause();
        synchronized(this) {
            checkFailure();
            BookSwap current=swaps.get(swap.id());
            if(current==null || current.waiting())throw new IOException("this swap is closed");
            // The memos of a demo record stay on this device; one kept from an ended swap takes no more.
            return new SwapRecord(new ReadingDocument(swap.id(),DEV_PASSAGE,null,current.ended()?Social.keptRecord():null),
                    comments.get(swap.id()),ME,"");
        }
    }

    @Override public List<Notice> notices() throws IOException {
        pause();
        synchronized(this) {
            checkFailure();
            List<Notice> latest=new ArrayList<>();
            // The friend request can also be answered on the friend screen; show what was answered there.
            for(Notice notice:notices)latest.add(0,notice.kind()==Notice.Kind.FRIEND_REQUEST?notice.withState(
                    answered(requestResults.get(notice.userId()))):notice);
            return latest;
        }
    }

    private static Notice.State answered(String result) {
        return result==null?Notice.State.PENDING:result.equals("Confirmed")?Notice.State.CONFIRMED:Notice.State.DECLINED;
    }

    @Override public Notice answer(Notice notice,boolean accept) throws IOException {
        if(notice.kind()==Notice.Kind.FRIEND_REQUEST) {
            if(accept)confirmRequest(notice.userId());else declineRequest(notice.userId());
            return notice.withState(accept?Notice.State.CONFIRMED:Notice.State.DECLINED);
        }
        pause();
        synchronized(this) {
            checkFailure();
            int at=notices.indexOf(notice);
            if(at<0 || notice.state()!=Notice.State.PENDING)throw new IOException("already answered");
            Notice answered=notice.withState(accept?Notice.State.CONFIRMED:Notice.State.DECLINED);
            notices.set(at,answered);
            if(accept)addDemoSwap(new BookSwap(notice.swapId(),notice.userId(),notice.handle(),notice.book(),"",
                    requestedBook.image(),BookSwap.Stage.READING),List.of());
            return answered;
        }
    }

    @Override public DiaryPage feed(LocalDate date) throws IOException {
        pause();
        synchronized(this) {
            checkFailure();
            LocalDate today=LocalDate.now(ZONE),day=date==null?today:date;
            if(day.isAfter(today))throw new IOException("that day has not come yet");
            TreeSet<LocalDate> days=new TreeSet<>();
            for(DemoPassage passage:visible())days.add(passage.day());
            List<DemoPassage> ofDay=visible().stream().filter(passage->passage.day().equals(day))
                    .sorted(Comparator.comparing((DemoPassage passage)->passage.at).reversed()).toList();
            Set<String> wrote=new HashSet<>();
            ofDay.forEach(passage->wrote.add(passage.handle));
            List<DiaryMember> members=new ArrayList<>(List.of(new DiaryMember(ME,"sujin",wrote.contains(ME))));
            for(Friend friend:friends.values())
                if(friend.added())members.add(new DiaryMember(friend.handle(),friend.name(),wrote.contains(friend.handle())));
            // Like the server: an empty day in between is skipped, and the page before today turns to today.
            LocalDate newer=day.equals(today)?null:Optional.ofNullable(days.higher(day)).orElse(today);
            return new DiaryPage(day,newer,days.lower(day),members,ofDay.stream().map(DemoSocial::entry).toList());
        }
    }

    @Override public List<DiaryDay> feedDays(YearMonth month) throws IOException {
        return counted(passage->YearMonth.from(passage.day()).equals(month),Comparator.naturalOrder(),Integer.MAX_VALUE);
    }

    @Override public List<DiaryDay> recentPages() throws IOException {
        return counted(passage->true,Comparator.reverseOrder(),4);
    }

    private List<DiaryDay> counted(Predicate<DemoPassage> wanted,Comparator<LocalDate> order,int limit) throws IOException {
        pause();
        synchronized(this) {
            checkFailure();
            Map<LocalDate,Integer> counts=new TreeMap<>(order);
            for(DemoPassage passage:visible())if(wanted.test(passage))counts.merge(passage.day(),1,Integer::sum);
            return counts.entrySet().stream().limit(limit).map(day->new DiaryDay(day.getKey(),day.getValue())).toList();
        }
    }

    /**
     * Loaded in the background as a page opens, so it leaves a failure set with
     * {@link #failNextRequest()} for the request the user makes.
     */
    @Override public BufferedImage clip(long passageId) throws IOException {
        pause();
        synchronized(this) {
            if(!visibleSentence(passageId).hasClip)throw new IOException("no picture for this sentence");
        }
        return demoClip(diary.get(passageId).text);
    }

    /** A page photo of the picked line stands in for the phone's picture: the line on paper, underlined in red. */
    private static BufferedImage demoClip(String line) {
        BufferedImage picture=new BufferedImage(560,220,BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g=picture.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        archivefever.ui.components.SceneImages.cover(g,AppTheme.image("images/main/book-popup-paper.png"),0,0,560,220);
        g.setColor(new java.awt.Color(60,53,50,90));
        g.setFont(archivefever.ui.theme.AppFonts.body(22));
        g.drawString("그것은 아무런 의미도 없다. 아마 어제였는지도.",24,42);
        g.drawString("양로원에서 전보가 왔다. 모친 사망.",24,182);
        g.setColor(new java.awt.Color(40,34,31));g.setFont(archivefever.ui.theme.AppFonts.body(26));
        g.drawString(line.length()>22?line.substring(0,22):line,24,112);
        g.setColor(new java.awt.Color(176,48,44));g.fillRect(20,124,520,3);
        g.dispose();
        return picture;
    }

    @Override public void stamp(long passageId,Stamp kind) throws IOException {
        if(kind==null)throw new IOException("choose a stamp");
        change(passageId,passage->passage.stamps.put(ME,kind));
    }

    @Override public void unstamp(long passageId) throws IOException {change(passageId,passage->passage.stamps.remove(ME));}

    @Override public void comment(long passageId,String text) throws IOException {
        String line=text==null?"":text.strip().replaceAll("\\s+"," ");
        if(line.isEmpty() || line.codePointCount(0,line.length())>MAX_COMMENT)throw new IOException("one line, up to 60 letters");
        change(passageId,passage->passage.comments.add(new DiaryComment(ME,line,Instant.now())));
    }

    @Override public void setHidden(long passageId,boolean hidden) throws IOException {
        change(passageId,passage->{
            if(!passage.handle.equals(ME))throw new IOException("this sentence is not yours");
            passage.hidden=hidden;
        });
    }

    private interface Change {void apply(DemoPassage passage) throws IOException;}

    private void change(long passageId,Change change) throws IOException {
        pause();
        synchronized(this) {
            checkFailure();
            change.apply(visibleSentence(passageId));
        }
    }

    /** What the user may read: their own sentences, and their friends' that are not hidden. */
    private List<DemoPassage> visible() {
        Set<String> circle=new HashSet<>();
        for(Friend friend:friends.values())if(friend.added())circle.add(friend.handle());
        return diary.values().stream().filter(passage->passage.handle.equals(ME)
                || circle.contains(passage.handle) && !passage.hidden).toList();
    }

    private DemoPassage visibleSentence(long passageId) throws IOException {
        DemoPassage passage=diary.get(passageId);
        if(passage==null || !visible().contains(passage))throw new IOException("this sentence is not shared");
        return passage;
    }

    private static DiaryEntry entry(DemoPassage passage) {
        Map<Stamp,List<String>> byKind=new EnumMap<>(Stamp.class);
        passage.stamps.forEach((handle,kind)->byKind.computeIfAbsent(kind,key->new ArrayList<>()).add(handle));
        List<StampCount> stamps=byKind.entrySet().stream().map(kind->new StampCount(kind.getKey(),kind.getValue().size(),
                kind.getValue().contains(ME))).toList();
        return new DiaryEntry(passage.id,passage.handle,passage.name,passage.handle.equals(ME),passage.book,passage.page,
                passage.text,passage.hasClip,passage.hidden,passage.at,stamps,passage.comments);
    }

    private Friend requireFriend(String id) throws IOException {
        Friend friend=friends.get(id);
        if(friend==null)throw new IOException("friend not found");
        return friend;
    }

    private void checkFailure() throws IOException {
        if(failNext) {failNext=false;throw new IOException("request failed");}
    }

    private void pause() throws IOException {
        try {Thread.sleep(latencyMillis);}
        catch(InterruptedException e) {Thread.currentThread().interrupt();throw new IOException("request canceled",e);}
    }
}
