package archivefever.ui.screens;

import archivefever.model.DiaryComment;
import archivefever.model.DiaryDay;
import archivefever.model.DiaryEntry;
import archivefever.model.DiaryMember;
import archivefever.model.DiaryPage;
import archivefever.model.Stamp;
import archivefever.model.StampCount;
import archivefever.social.Social;
import archivefever.ui.components.BinderPage;
import archivefever.ui.components.DiaryCalendar;
import archivefever.ui.components.PageTurn;
import archivefever.ui.components.SceneImages;
import archivefever.ui.components.StampTray;
import archivefever.ui.theme.*;
import javax.swing.*;
import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Our Diary: one day of what the user and their friends collected, on a binder page,
 * turned day by day to the days with something on them.
 */
final class DiaryPanel extends SocialPanel {
    private static final ZoneId ZONE=ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter HEADER_DATE=DateTimeFormatter.ofPattern("EEE, MMM d",Locale.ENGLISH);
    private static final DateTimeFormatter LINK_DATE=DateTimeFormatter.ofPattern("MMM d",Locale.ENGLISH);
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("h:mm a",Locale.ENGLISH);
    private static final BufferedImage DAMASK=AppTheme.image("images/social/damask.png");
    private static final BufferedImage PAPER=AppTheme.image("images/main/book-popup-paper.png");
    private static final BufferedImage BUST_A=AppTheme.image("images/social/bust-a.png");
    private static final BufferedImage BUST_B=AppTheme.image("images/social/bust-b.png");
    private static final BufferedImage WALL=AppTheme.image("images/read/wall.png");
    private static final Map<Stamp,BufferedImage> STAMPS=new EnumMap<>(Stamp.class);
    static {for(Stamp stamp:Stamp.values())STAMPS.put(stamp,StampTray.image(stamp));}
    private static final Color HIGHLIGHT=new Color(242,209,107,150), TAPE=new Color(226,212,178,190);
    private static final FontRenderContext MEASURE=new FontRenderContext(null,true,true);
    private static final int RIGHT=392, MEMBER_X=20, MEMBER_Y=76, MEMBER_SIZE=30, MEMBER_STEP=24, LINK_Y=736;
    private static final int SHEET_WIDTH=BinderPage.sheetSize().width, MAX_LINE=60;

    private Social social;
    private final Runnable archive;
    private final Runnable pageTurnSound;
    private final BinderPage binder=new BinderPage();
    private final Sheet sheet=new Sheet();
    private final JButton friendsLink, membersRow;
    private final JButton newerLink=hit("다음 날짜",14,LINK_Y-6,120,26,()->turn(true));
    private final JButton olderLink=hit("이전 날짜",RIGHT-110,LINK_Y-6,116,26,()->turn(false));
    private final JButton findFriend, archiveSentence;
    /** Pictures of picked lines by passage: each never changes, and a page asks for them again when it comes back. */
    private final Map<Long,BufferedImage> clips=new ConcurrentHashMap<>();
    private final StampTray tray=new StampTray(this::stampChosen,this::stampLifted);
    /** The sentence the open tray is for. */
    private long trayFor=-1;
    /** One line for a sentence, typed where "+ write a line" was. */
    private final JTextField line=new JTextField();
    /** Which sentence of the page the line is being written under; -1 for none. */
    private int editing=-1;
    private DiaryPage page;
    private LocalDate wanted;
    /** The month calendar, laid on the binder in place of the day's page while it is open. */
    private final DiaryCalendar calendar=new DiaryCalendar(this::pickDay,this::loadMonth);
    private final JButton openCalendar=hit("달력 열기",236,36,160,26,this::openCalendar);
    private final JButton closeCalendar=hit("달력 닫기",288,36,108,26,this::closeCalendar);
    private boolean calendarOpen;
    private List<DiaryDay> recent=List.of();

    /** The page lifted while it is turned, drawn over the whole screen. */
    private final PageTurn turner;
    /** The day a turn goes to, and that day's page once it has come. */
    private LocalDate turnTo;
    private DiaryPage turnPage;
    private Point dragFrom;
    private boolean sideways;

    private record MonthView(List<DiaryDay> days,List<DiaryDay> recent) {}

    /**
     * @param openFriends opens the friend list
     * @param searchFriends opens friend search, for when the user has no friends yet
     * @param archive goes to collecting a sentence; null leaves the link out
     */
    DiaryPanel(Social social,Runnable openFriends,Runnable searchFriends,Runnable archive,Runnable pageTurnSound) {
        super("diary");
        this.social=social;this.archive=archive;
        this.pageTurnSound=pageTurnSound;
        friendsLink=hit("친구 목록",318,80,78,24,openFriends);
        membersRow=hit("멤버 보기",MEMBER_X-2,MEMBER_Y-2,140,MEMBER_SIZE+4,openFriends);
        findFriend=link("find a friend","친구 찾기",0,0,130,24,typewriter(16),AppColors.INK);
        findFriend.addActionListener(e->searchFriends.run());
        archiveSentence=link("archive a sentence","문장 모으기",0,0,190,24,typewriter(16),AppColors.INK);
        if(archive!=null)archiveSentence.addActionListener(e->archive.run());
        setUpLine();
        binder.setBounds(4,116,404,596);
        binder.setContent(sheet);
        sheet.setLayout(null);
        Rectangle paper=BinderPage.sheetBounds();
        paper.translate(binder.getX(),binder.getY());
        turner=new PageTurn(paper,this::turned);
        turner.setBounds(0,0,412,917);
        add(turner);
        listenForTurn();
        for(JComponent component:new JComponent[]{friendsLink,membersRow,newerLink,olderLink,openCalendar,closeCalendar,binder})add(component);
        // A mouse press would leave the focus box on the other one as the header changes over.
        openCalendar.setFocusable(false);closeCalendar.setFocusable(false);
        refreshLinks();
        setStatusArea(380,true);
    }

    void setSocial(Social social) {this.social=social;reset();}

    void reset() {
        cancelRequests();clips.clear();page=null;wanted=null;recent=List.of();
        turner.stop();turnTo=null;turnPage=null;
        calendarOpen=false;binder.setContent(sheet);sheet.rebuild();refreshLinks();repaint();
    }

    /** Opens the calendar on the month of the day shown, with the recent pages under it. */
    private void openCalendar() {
        if(page==null || isBusy())return;
        LocalDate shown=page.date();
        YearMonth month=YearMonth.from(shown);
        request("loading...",()->new MonthView(social.feedDays(month),social.recentPages()),loaded->{
            recent=loaded.recent();
            calendar.open(month,loaded.days(),recent,today(),shown);
            tray.close();editing=-1;calendarOpen=true;
            binder.setContent(calendar);refreshLinks();repaint();
        });
    }

    private void loadMonth(YearMonth month) {
        if(isBusy() || !calendarOpen)return;
        request("loading...",()->social.feedDays(month),days->calendar.open(month,days,recent,today(),page==null?null:page.date()));
    }

    /** Back to the day's page as it was. */
    private void closeCalendar() {
        if(!calendarOpen)return;
        calendarOpen=false;sheet.rebuild();binder.setContent(sheet);refreshLinks();repaint();
    }

    private void pickDay(LocalDate day) {
        if(isBusy())return;
        closeCalendar();show(day);
    }

    private static LocalDate today() {return LocalDate.now(ZONE);}

    /** Opens a day's page; null is today. */
    void show(LocalDate date) {
        wanted=date;
        request("loading...",()->social.feed(date),this::display);
    }

    private void display(DiaryPage loaded) {
        // The same day loaded again, after a stamp or a line, stays where the reader was.
        boolean sameDay=page!=null && page.date().equals(loaded.date());
        page=loaded;editing=-1;
        if(calendarOpen) {calendarOpen=false;binder.setContent(sheet);}
        sheet.rebuild();
        if(!sameDay)binder.scrollTo(0);
        refreshLinks();loadClips(loaded);repaint();
    }

    /** A sideways drag on the paper turns the page; an upright one is the binder's, to scroll. */
    private void listenForTurn() {
        java.awt.event.MouseAdapter drag=new java.awt.event.MouseAdapter() {
            private Point at(java.awt.event.MouseEvent e) {return SwingUtilities.convertPoint(e.getComponent(),e.getPoint(),DiaryPanel.this);}
            @Override public void mousePressed(java.awt.event.MouseEvent e) {dragFrom=at(e);sideways=false;}
            @Override public void mouseDragged(java.awt.event.MouseEvent e) {
                if(dragFrom==null)return;
                Point now=at(e);
                int dx=now.x-dragFrom.x, dy=now.y-dragFrom.y;
                if(!sideways) {
                    if(Math.abs(dx)<BinderPage.DRAG_START && Math.abs(dy)<BinderPage.DRAG_START)return;
                    // Decided once, as the binder decides: an upright drag never turns the page.
                    if(Math.abs(dx)<=Math.abs(dy) || !pickUp(dx<0)) {dragFrom=null;return;}
                    sideways=true;
                }
                turner.drag(dx);
            }
            @Override public void mouseReleased(java.awt.event.MouseEvent e) {
                if(sideways)turner.release();
                dragFrom=null;sideways=false;
            }
        };
        sheet.addMouseListener(drag);sheet.addMouseMotionListener(drag);
        binder.addMouseListener(drag);binder.addMouseMotionListener(drag);
    }

    /**
     * Picks the page up to turn it back a day, or the newer page to bring it back; false when
     * there is no such day, or the page is in the middle of something.
     */
    private boolean pickUp(boolean older) {
        if(page==null || calendarOpen || editing>=0 || isBusy() || turner.isTurning())return false;
        LocalDate to=older?page.older():page.newer();
        if(to==null)return false;
        pageTurnSound.run();
        tray.close();
        turnTo=to;turnPage=null;
        turner.start(older,writing(page,binder.scroll()),null,binder.paper());
        fetchTurnPage(to);
        return true;
    }

    /** Loads the day being turned to while the page moves, without the loading note. */
    private void fetchTurnPage(LocalDate day) {
        Social from=social;
        new SwingWorker<DiaryPage,Void>() {
            @Override protected DiaryPage doInBackground() throws Exception {return from.feed(day);}
            @Override protected void done() {
                try {
                    DiaryPage loaded=get();
                    if(from!=social || !day.equals(turnTo))return;
                    turnPage=loaded;loadClips(loaded);
                    turner.setNeighbor(writing(loaded,0));
                } catch(Exception ignored) {
                    // The turn ends with an ordinary load, which says what went wrong.
                }
            }
        }.execute();
    }

    private void turned(boolean over) {
        LocalDate to=turnTo;DiaryPage loaded=turnPage;
        turnTo=null;turnPage=null;
        if(!over || to==null)return;
        if(loaded!=null)display(loaded);else show(to);
    }

    /** What is written on a day's page, as much as shows from that scroll, on clear ground. */
    private BufferedImage writing(DiaryPage day,int scroll) {
        Dimension size=BinderPage.sheetSize();
        BufferedImage image=new BufferedImage(size.width,size.height,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=image.createGraphics();
        g.translate(0,-scroll);g.setClip(0,scroll,size.width,size.height);
        sheet.paintPage(g,day);
        g.dispose();
        return image;
    }

    /** For tests: drags the paper sideways by this much, letting go of it or not. */
    void dragForTest(int dx,boolean letGo) {
        int y=binder.scroll()+400;
        long now=System.currentTimeMillis();
        sheet.dispatchEvent(new java.awt.event.MouseEvent(sheet,java.awt.event.MouseEvent.MOUSE_PRESSED,now,0,250,y,1,false,1));
        for(int step=1;step<=4;step++)
            sheet.dispatchEvent(new java.awt.event.MouseEvent(sheet,java.awt.event.MouseEvent.MOUSE_DRAGGED,now,0,250+dx*step/4,y,0,false,1));
        if(letGo)letGoForTest();
    }

    /** For tests: lets go of a page held by {@link #dragForTest}. */
    void letGoForTest() {
        sheet.dispatchEvent(new java.awt.event.MouseEvent(sheet,java.awt.event.MouseEvent.MOUSE_RELEASED,
                System.currentTimeMillis(),0,250,binder.scroll()+400,1,false,1));
    }

    boolean isTurningForTest() {return turner.isTurning();}

    /** Runs a change to the day's page, then loads the page again to show it as the server keeps it. */
    private void change(String doing,java.util.concurrent.Callable<?> work) {
        if(page==null)return;
        LocalDate day=page.date();
        request(doing,work,done->show(day));
    }

    private void setUpLine() {
        line.setFont(AppFonts.body(13));line.setForeground(AppColors.INK);line.setCaretColor(AppColors.INK);
        line.setOpaque(false);line.setBorder(null);
        line.getAccessibleContext().setAccessibleName("한 줄 입력");
        // One line, as long as a comment may be: a line break becomes a space, and typing stops at the limit.
        ((javax.swing.text.AbstractDocument)line.getDocument()).setDocumentFilter(new javax.swing.text.DocumentFilter() {
            @Override public void insertString(FilterBypass bypass,int at,String text,javax.swing.text.AttributeSet style)
                    throws javax.swing.text.BadLocationException {replace(bypass,at,0,text,style);}
            @Override public void replace(FilterBypass bypass,int at,int length,String text,javax.swing.text.AttributeSet style)
                    throws javax.swing.text.BadLocationException {
                String added=text==null?"":text.replaceAll("[\r\n]+"," ");
                String now=bypass.getDocument().getText(0,bypass.getDocument().getLength());
                int room=MAX_LINE-(now.codePointCount(0,now.length())-now.substring(at,at+length).codePointCount(0,length));
                if(added.codePointCount(0,added.length())>room)
                    added=room<=0?"":added.substring(0,added.offsetByCodePoints(0,room));
                bypass.replace(at,length,added,style);
            }
        });
        line.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) {sheet.repaint();}
            public void removeUpdate(javax.swing.event.DocumentEvent e) {sheet.repaint();}
            public void changedUpdate(javax.swing.event.DocumentEvent e) {sheet.repaint();}
        });
        line.addActionListener(e->postLine());
        line.getInputMap().put(KeyStroke.getKeyStroke("ESCAPE"),"cancel-line");
        line.getActionMap().put("cancel-line",new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) {cancelLine();}
        });
    }

    private void startLine(int index) {
        if(isBusy())return;
        tray.close();editing=index;line.setText("");sheet.rebuild();
        line.requestFocusInWindow();
    }

    private void cancelLine() {editing=-1;sheet.rebuild();}

    /** Posts the line; one that is refused stays in the box, to fix and post again. */
    private void postLine() {
        if(page==null || editing<0 || editing>=page.entries().size() || isBusy())return;
        long passage=page.entries().get(editing).passageId();
        String text=line.getText();
        change("posting...",()->{social.comment(passage,text);return null;});
    }

    /**
     * Hides one of the user's sentences from friends, or shares it again: the page changes at
     * once, and changes back if the server refuses.
     */
    private void setHidden(DiaryEntry entry,boolean hidden) {
        if(isBusy())return;
        long passage=entry.passageId();
        markHidden(passage,hidden);
        request("",()->{social.setHidden(passage,hidden);return null;},done->markHidden(passage,hidden),
                ()->markHidden(passage,!hidden));
    }

    private void markHidden(long passage,boolean hidden) {
        if(page==null)return;
        page=new DiaryPage(page.date(),page.newer(),page.older(),page.members(),page.entries().stream()
                .map(entry->entry.passageId()==passage?entry.withHidden(hidden):entry).toList());
        sheet.rebuild();
    }

    private void openTray(DiaryEntry entry,Point at) {
        if(isBusy())return;
        trayFor=entry.passageId();
        tray.open(at,entry.myStamp());
        sheet.setComponentZOrder(tray,0);
        // The paper grows under a tray opened near its end, and scrolls to show all of it.
        sheet.reach(at.y+StampTray.HEIGHT+12);
        binder.scrollTo(Math.max(binder.scroll(),at.y+StampTray.HEIGHT+12-BinderPage.sheetSize().height));
        sheet.repaint();
    }

    private void stampChosen(Stamp kind) {
        long passage=trayFor;
        change("stamping...",()->{social.stamp(passage,kind);return null;});
    }

    private void stampLifted() {
        long passage=trayFor;
        change("lifting...",()->{social.unstamp(passage);return null;});
    }

    LocalDate shownDate() {return page==null?null:page.date();}

    boolean isBusyForTest() {return isBusy();}

    /** A date link turns the page all the way by itself. */
    private void turn(boolean newer) {
        if(pickUp(!newer))turner.complete();
    }

    private void refreshLinks() {
        boolean day=!calendarOpen;
        newerLink.setVisible(day && page!=null && page.newer()!=null);
        olderLink.setVisible(day && page!=null && page.older()!=null);
        friendsLink.setVisible(day);membersRow.setVisible(day);
        openCalendar.setVisible(day && page!=null);closeCalendar.setVisible(calendarOpen);
        if(page==null)return;
        // Each covers just what it says: the date with its icon, or "back to ...".
        FontMetrics metrics=getFontMetrics(typewriter(15));
        int date=metrics.stringWidth(HEADER_DATE.format(page.date())), back=metrics.stringWidth(backWords());
        openCalendar.setBounds(RIGHT-date-24,40,date+28,22);
        closeCalendar.setBounds(RIGHT-back-4,40,back+8,22);
    }

    private String backWords() {return "back to "+LINK_DATE.format(page.date());}

    /** Off the event thread, one at a time per picture; a picture that will not come leaves the text in its place. */
    private void loadClips(DiaryPage shown) {
        Social from=social;
        for(DiaryEntry entry:shown.entries()) {
            if(!entry.hasClip() || clips.containsKey(entry.passageId()))continue;
            new SwingWorker<BufferedImage,Void>() {
                @Override protected BufferedImage doInBackground() throws Exception {return from.clip(entry.passageId());}
                @Override protected void done() {
                    try {
                        BufferedImage picture=get();
                        if(picture!=null && from==social) {clips.put(entry.passageId(),picture);sheet.repaint();}
                    } catch(Exception ignored) {}
                }
            }.execute();
        }
    }

    @Override void paintScene(Graphics2D g) {
        SceneImages.cover(g,DAMASK,-6,-1,418,557);
        SceneImages.cover(g,DAMASK,-4,556,418,557);
        Graphics2D wall=(Graphics2D)g.create();wall.clipRect(0,830,412,87);
        SceneImages.cover(wall,WALL,-51,830,496,917);wall.dispose();
        drawText(g,"Our Diary",typewriter(26),AppColors.INK,20,40,false);
        if(page==null)return;
        if(calendarOpen) {
            Font back=typewriter(15);
            String words=backWords();
            drawText(g,words,back,AppColors.INK,RIGHT-textWidth(g,words,back),50,false);
            return;
        }
        List<DiaryMember> members=page.members();
        // The first is drawn last, so the user's own bust sits on top of the row.
        for(int i=members.size()-1;i>=0;i--)paintBust(g,members.get(i).wrote(),i,MEMBER_X+i*MEMBER_STEP,MEMBER_Y,MEMBER_SIZE);
        Font small=typewriter(15);
        String date=HEADER_DATE.format(page.date());
        float dateX=RIGHT-textWidth(g,date,small);
        drawText(g,date,small,AppColors.INK,dateX,50,false);
        paintCalendar(g,(int)dateX-22,49);
        drawText(g,"friends ›",small,AppColors.INK,RIGHT-textWidth(g,"friends ›",small),84,false);
        Font linkFont=typewriter(13);
        if(page.newer()!=null)drawText(g,"‹ "+LINK_DATE.format(page.newer()),linkFont,AppColors.INK,20,LINK_Y,false);
        if(page.older()!=null) {
            String older=LINK_DATE.format(page.older())+" ›";
            drawText(g,older,linkFont,AppColors.INK,RIGHT-textWidth(g,older,linkFont),LINK_Y,false);
        }
    }

    private static void paintCalendar(Graphics2D g,int x,int y) {
        g.setColor(AppColors.INK);
        g.setStroke(new BasicStroke(1.2f));g.drawRect(x+1,y+3,13,11);
        g.fillRect(x+1,y+3,14,4);g.fillRect(x+4,y+1,1,4);g.fillRect(x+11,y+1,1,4);
        for(int row=0;row<2;row++)for(int column=0;column<3;column++)g.fillRect(x+4+column*3,y+8+row*3,2,2);
    }

    /** A bust in a paper circle; someone who collected a sentence that day gets an ink ring. */
    private static void paintBust(Graphics2D g,boolean wrote,int index,int x,int y,int size) {
        Shape circle=new Ellipse2D.Float(x,y,size,size);
        g.setColor(AppColors.WALL);g.fill(circle);
        Graphics2D inside=(Graphics2D)g.create();inside.clip(circle);
        int bust=Math.round(size*1.35f);
        inside.drawImage(index%2==0?BUST_A:BUST_B,x+(size-bust)/2,y+size/8,bust,bust,null);inside.dispose();
        g.setColor(wrote?AppColors.INK:AppColors.LIGHT_BROWN);g.setStroke(new BasicStroke(wrote?2f:1f));
        g.draw(new Ellipse2D.Float(x+.5f,y+.5f,size-1,size-1));
    }

    /** "12m ago" within the hour, "3h ago" within the day, then the time of day. */
    static String when(Instant at,Instant now) {
        if(at==null)return "";
        Duration since=Duration.between(at,now);
        if(since.isNegative() || since.toMinutes()<1)return "just now";
        if(since.toMinutes()<60)return since.toMinutes()+"m ago";
        if(since.toHours()<24)return since.toHours()+"h ago";
        return CLOCK.format(at.atZone(ZONE));
    }

    /** The user as their comments show them: the first on the member row. */
    private String myName() {return page==null || page.members().isEmpty()?"":bare(page.members().get(0).handle());}

    private static String bare(String handle) {return handle.startsWith("@")?handle.substring(1):handle;}

    /** The text cut to lines no wider than the width, at most that many; the last ends in "…" if cut. */
    private static List<String> lines(String text,Font font,float width,int most) {
        List<String> lines=new ArrayList<>();
        if(text==null || text.isBlank())return lines;
        // Korean breaks between words, as it is written; a word wider than the line is cut where it must be.
        StringBuilder line=new StringBuilder();
        for(String word:text.strip().split("\s+")) {
            String tried=line.isEmpty()?word:line+" "+word;
            if(line.isEmpty() || new TextLayout(tried,font,MEASURE).getAdvance()<=width) {line.setLength(0);line.append(tried);continue;}
            lines.add(line.toString());line.setLength(0);line.append(word);
        }
        if(!line.isEmpty())lines.add(line.toString());
        List<String> fitted=new ArrayList<>();
        for(String each:lines) {
            String rest=each;
            while(new TextLayout(rest,font,MEASURE).getAdvance()>width && rest.length()>1) {
                int cut=rest.length()-1;
                while(cut>1 && new TextLayout(rest.substring(0,cut),font,MEASURE).getAdvance()>width)cut--;
                fitted.add(rest.substring(0,cut));rest=rest.substring(cut);
            }
            fitted.add(rest);
        }
        if(fitted.size()>most) {
            fitted=new ArrayList<>(fitted.subList(0,most));
            fitted.set(most-1,fitted.get(most-1)+"…");
        }
        return fitted;
    }

    /** The paper on the binder: the day's sentences, or a word on why there are none. */
    private final class Sheet extends JComponent {
        private static final int AUTHOR=25, CARD_TOP=33, CLIP_HEIGHT=126, TEXT_HEIGHT=115, STAMP=38;
        private static final int COMMENT_LINE=26, ENTRY_GAP=22, BOTTOM_ROOM=40, INPUT_ROOM=20;
        private static final int LINE_COUNT_X=231, LINE_POST_X=266;
        private static final float FADED=.38f;
        private static final Color LINE_BOX=new Color(28,36,69,140);
        private final List<Integer> tops=new ArrayList<>();
        private int height=BinderPage.sheetSize().height;

        Sheet() {
            // A click elsewhere on the paper puts the tray away.
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mousePressed(java.awt.event.MouseEvent e) {tray.close();}
            });
        }

        void rebuild() {
            removeAll();tops.clear();
            tray.close();add(tray);
            int y=6;
            if(page!=null && page.entries().isEmpty()) {
                boolean alone=page.members().size()<=1;
                JButton action=alone?findFriend:archiveSentence;
                action.setLocation((SHEET_WIDTH-action.getWidth())/2,232);
                action.setVisible(alone || archive!=null);
                add(action);
            } else if(page!=null) {
                y=layOut();
                for(int i=0;i<page.entries().size();i++)addControls(page.entries().get(i),i,tops.get(i));
            }
            height=Math.max(BinderPage.sheetSize().height,y+BOTTOM_ROOM);
            revalidate();binder.contentChanged();repaint();
        }

        /** Where each sentence of the page starts; returns where the last one ends. */
        private int layOut() {
            tops.clear();
            int y=6;
            for(DiaryEntry entry:page.entries()) {tops.add(y);y+=entryHeight(entry)+ENTRY_GAP;}
            return y;
        }

        /** Paints another day's page as this paper would show it, then puts this one back. */
        void paintPage(Graphics2D g,DiaryPage day) {
            DiaryPage shown=page;int shownEditing=editing;List<Integer> shownTops=new ArrayList<>(tops);
            try {
                if(day!=shown) {page=day;editing=-1;layOut();}
                paintComponent(g);
            } finally {
                page=shown;editing=shownEditing;tops.clear();tops.addAll(shownTops);
            }
        }

        @Override public Dimension getPreferredSize() {return new Dimension(SHEET_WIDTH,height);}

        /** Makes the paper at least this tall, for something laid over its end. */
        void reach(int bottom) {if(bottom>height) {height=bottom;binder.contentChanged();}}

        private int stampRow(DiaryEntry entry,int top) {return top+CARD_TOP+cardHeight(entry)+8;}

        /** Where each stamp of the row starts, and last where "+ stamp" does. */
        private int[] stampXs(DiaryEntry entry) {
            int[] xs=new int[entry.stamps().size()+1];
            int x=0;
            for(int i=0;i<entry.stamps().size();i++) {
                xs[i]=x;
                x+=STAMP+3+Math.round(new TextLayout("×"+entry.stamps().get(i).count(),AppFonts.body(12.5f),MEASURE).getAdvance())+12;
            }
            xs[xs.length-1]=x+(entry.stamps().isEmpty()?0:2);
            return xs;
        }

        /** The click targets of a sentence: the user's own stamp and "+ stamp" open the tray under the row. */
        private void addControls(DiaryEntry entry,int index,int top) {
            int row=stampRow(entry,top);
            int[] xs=stampXs(entry);
            Point under=new Point(9,row+STAMP+2);
            for(int i=0;i<entry.stamps().size();i++)
                if(entry.stamps().get(i).mine())add(hit("내 도장 "+index,xs[i],row,STAMP,STAMP,()->openTray(entry,under)));
            add(hit("도장 찍기 "+index,xs[xs.length-1]-3,row+7,56,24,()->openTray(entry,under)));
            if(entry.mine()) {
                Font label=typewriter(12.5f);
                if(entry.hidden())add(hit("공유하기 글 "+index,shareX(label)-3,row+7,width("share",label)+8,24,()->setHidden(entry,false)));
                else add(hit("숨기기 글 "+index,hideX(label)-3,row+7,width("hide",label)+8,24,()->setHidden(entry,true)));
            }
            int write=writeRow(entry,top);
            if(editing==index) {
                int start=23+Math.round(new TextLayout(myName()+":",AppFonts.body(13.4f),MEASURE).getAdvance())+6;
                line.setBounds(start,write-2,LINE_COUNT_X-6-start,22);add(line);
                add(hit("한 줄 남기기",LINE_POST_X-2,write-3,36,24,DiaryPanel.this::postLine));
            } else add(hit("한 줄 쓰기 "+index,20,write-5,100,24,()->startLine(index)));
        }

        private int width(String text,Font font) {return Math.round(new TextLayout(text,font,MEASURE).getAdvance());}

        private int shareX(Font label) {return SHEET_WIDTH-4-width("share",label);}

        private int hideX(Font label) {return SHEET_WIDTH-4-width("hide",label);}

        private int writeRow(DiaryEntry entry,int top) {return stampRow(entry,top)+STAMP+10+entry.comments().size()*COMMENT_LINE;}

        private int cardHeight(DiaryEntry entry) {return entry.hasClip()?CLIP_HEIGHT:TEXT_HEIGHT;}

        private int entryHeight(DiaryEntry entry) {
            // Author, card, stamp row, the comments, and "+ write a line".
            return CARD_TOP+cardHeight(entry)+8+STAMP+10+entry.comments().size()*COMMENT_LINE+18
                    +(page.entries().indexOf(entry)==editing?INPUT_ROOM:0);
        }

        @Override protected void paintComponent(Graphics graphics) {
            if(page==null)return;
            Graphics2D g=(Graphics2D)graphics.create();smooth(g);
            if(page.entries().isEmpty()) {
                String words=page.members().size()<=1?"Just you for now.":"No notes yet today.";
                Font font=typewriter(20);
                drawText(g,words,font,AppColors.INK,(SHEET_WIDTH-textWidth(g,words,font))/2,196,false);
            }
            Instant now=Instant.now();
            Rectangle visible=g.getClipBounds();
            for(int i=0;i<page.entries().size();i++) {
                DiaryEntry entry=page.entries().get(i);
                int top=tops.get(i),bottom=top+entryHeight(entry)+ENTRY_GAP;
                if(visible!=null && (bottom<visible.y || top>visible.y+visible.height))continue;
                paintEntry(g,entry,top,i,now);
                if(i<page.entries().size()-1)paintDashes(g,bottom-ENTRY_GAP/2-6);
            }
            g.dispose();
        }

        private void paintEntry(Graphics2D g,DiaryEntry entry,int top,int index,Instant now) {
            paintBust(g,false,index+1,0,top,AUTHOR);
            String line=bare(entry.authorHandle())+" · 『"+entry.bookTitle()+"』 · "+when(entry.createdAt(),now);
            Font author=fitted(g,line,AppFonts.body(13),SHEET_WIDTH-40);
            drawText(g,line,author,AppColors.INK,33,top+5,false);
            int y=top+CARD_TOP;
            // A hidden sentence is faded: the card and its stamps, not the line the user may still write.
            Graphics2D faded=(Graphics2D)g.create();
            if(entry.hidden())faded.setComposite(AlphaComposite.SrcOver.derive(FADED));
            if(entry.hasClip())paintClip(faded,clips.get(entry.passageId()),entry,y);else paintWords(faded,entry.text(),y);
            y=stampRow(entry,top);
            int[] xs=stampXs(entry);
            Font count=AppFonts.body(12.5f);
            for(int i=0;i<entry.stamps().size();i++) {
                StampCount stamp=entry.stamps().get(i);
                faded.drawImage(STAMPS.get(stamp.kind()),xs[i],y,STAMP,STAMP,null);
                drawText(faded,"×"+stamp.count(),count,AppColors.INK,xs[i]+STAMP+3,y+12,false);
            }
            Font label=typewriter(12.5f);
            drawText(faded,"+ stamp",label,AppColors.LIGHT_BROWN,xs[xs.length-1],y+13,false);
            faded.dispose();
            if(entry.mine() && entry.hidden()) {
                String hidden="Hidden from friends";
                int share=shareX(label);
                drawText(g,hidden,label,AppColors.LIGHT_BROWN,share-8-textWidth(g,hidden,label),y+13,false);
                drawText(g,"share",label,AppColors.INK,share,y+13,true);
            } else if(entry.mine())drawText(g,"hide",label,AppColors.LIGHT_BROWN,hideX(label),y+13,true);
            y+=STAMP+10;
            int threadTop=y-2;
            Font words=AppFonts.body(13.4f);
            for(DiaryComment comment:entry.comments()) {
                String text=bare(comment.authorHandle())+": "+comment.text();
                drawText(g,text,fitted(g,text,words,SHEET_WIDTH-30),AppColors.INK,23,y,false);
                y+=COMMENT_LINE;
            }
            int threadBottom=y+14;
            if(index==editing) {
                // Who writes, the box, how many letters are left to use, and how to post.
                drawText(g,myName()+":",words,AppColors.INK,23,y,false);
                g.setColor(LINE_BOX);g.setStroke(new BasicStroke(1f));g.drawRect(20,y-4,SHEET_WIDTH-24,24);
                String typed=DiaryPanel.this.line.getText();
                String used=typed.codePointCount(0,typed.length())+"/"+MAX_LINE;
                drawText(g,used,typewriter(10.1f),AppColors.LIGHT_BROWN,LINE_COUNT_X,y+5,false);
                drawText(g,"post",typewriter(14),AppColors.INK,LINE_POST_X,y+2,false);
                drawText(g,"one line · no line breaks · Enter to post",typewriter(10.1f),AppColors.LIGHT_BROWN,23,y+27,false);
                threadBottom=y+38;
            } else drawText(g,"+ write a line",label,AppColors.LIGHT_BROWN,23,y,false);
            g.setColor(AppColors.LIGHT_BROWN);g.fillRect(14,threadTop,1,threadBottom-threadTop);
        }

        /** The picture of the picked lines on white, slightly askew, held by two strips of tape. */
        private void paintClip(Graphics2D g,BufferedImage picture,DiaryEntry entry,int y) {
            if(picture==null) {paintWords(g,entry.text(),y);return;}
            Graphics2D card=(Graphics2D)g.create();
            card.rotate(Math.toRadians(-1),150,y+CLIP_HEIGHT/2.0);
            card.setColor(new Color(0,0,0,40));card.fillRect(6,y+4,295,CLIP_HEIGHT);
            card.setColor(Color.WHITE);card.fillRect(2,y,295,CLIP_HEIGHT);
            Graphics2D photo=(Graphics2D)card.create();photo.clipRect(8,y+6,283,CLIP_HEIGHT-12);
            SceneImages.cover(photo,picture,8,y+6,283,CLIP_HEIGHT-12);photo.dispose();
            paintTape(card,2,y-8);paintTape(card,252,y-6);
            card.dispose();
        }

        /** Without a picture: the sentence on a pale slip, marked with a highlighter. */
        private void paintWords(Graphics2D g,String text,int y) {
            Graphics2D card=(Graphics2D)g.create();
            card.rotate(Math.toRadians(1),160,y+TEXT_HEIGHT/2.0);
            card.setColor(new Color(0,0,0,30));card.fillRect(25,y+4,276,TEXT_HEIGHT);
            card.setColor(Color.WHITE);card.fillRect(21,y,276,TEXT_HEIGHT);
            // The paper's own see-through, on top of any fading of the whole card.
            float alpha=card.getComposite() instanceof AlphaComposite composite?composite.getAlpha():1f;
            card.setComposite(AlphaComposite.SrcOver.derive(.55f*alpha));
            SceneImages.cover(card,PAPER,21,y,276,TEXT_HEIGHT);
            card.setComposite(AlphaComposite.SrcOver.derive(alpha));
            Font font=AppFonts.body(15);
            List<String> lines=lines(text,font,220,3);
            int lineHeight=26, first=y+(TEXT_HEIGHT-lines.size()*lineHeight)/2+4;
            for(int i=0;i<lines.size();i++) {
                float width=textWidth(card,lines.get(i),font), x=159-width/2;
                card.setColor(HIGHLIGHT);card.fillRect(Math.round(x)-4,first+i*lineHeight+8,Math.round(width)+8,11);
                drawText(card,lines.get(i),font,AppColors.INK,x,first+i*lineHeight,false);
            }
            paintTape(card,21,y-8);
            card.dispose();
        }

        private void paintTape(Graphics2D g,int x,int y) {g.setColor(TAPE);g.fillRect(x,y,46,16);}

        private void paintDashes(Graphics2D g,int y) {
            drawText(g,"- ".repeat(23).strip(),typewriter(12.5f),AppColors.LIGHT_BROWN,0,y,false);
        }
    }
}
