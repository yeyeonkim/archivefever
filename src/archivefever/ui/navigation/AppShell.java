package archivefever.ui.navigation;

import archivefever.app.LibraryController;
import archivefever.mock.DemoBooks;
import archivefever.mock.DemoSocial;
import archivefever.model.BookSwap;
import archivefever.model.SwapRecord;
import archivefever.social.Social;
import archivefever.ui.components.ChoicePopup;
import archivefever.audio.SoundPlayer;
import archivefever.ui.components.ScanConfirmationPopup;
import archivefever.model.BookSpine;
import archivefever.ui.components.BookSelectionPopup;
import archivefever.ui.components.NotificationPopup;
import archivefever.ui.components.ProfilePopup;
import archivefever.ui.components.ReadingText;
import archivefever.ui.screens.*;
import archivefever.ui.components.BookmarkNavigation;
import archivefever.ui.theme.AppTheme;
import javax.swing.*;
import java.awt.*;

public final class AppShell extends JPanel {
    private final CardLayout screens=new CardLayout();
    private final JPanel content=new JPanel(screens);
    private final BookmarkNavigation navigation;
    private final BookSelectionPopup selectionPopup;
    private final NotificationPopup notificationPopup;
    private final ProfilePopup profilePopup;
    private final MenuPanel menuPanel;
    private final AddBookPanel addBookPanel;
    private final BookSearchPanel bookSearchPanel;
    /** Whether the search by title is showing in the add-book screen's place. */
    private boolean bookSearching;
    private final SentenceScanPanel sentenceScanPanel;
    private final ScanConfirmationPopup scanPopup;
    private final DemoSocial demoSocial=new DemoSocial(250,DemoBooks.load());
    /** Friends, swaps and notifications: demo data until {@link #connectSocial} names the server's. */
    private Social social=demoSocial;
    private final FriendPanel friendPanel;
    private final BookSwapPanel bookSwapPanel;
    private final ChoicePopup choicePopup=new ChoicePopup(this::dismissChoice);
    private final Runnable shutterSound;
    private final Runnable notificationSound;
    private final Runnable editSound;
    private final Runnable pageTurnSound;
    private Destination currentDestination;
    private boolean loggedIn;
    private boolean embedded;
    private final MainPanel mainPanel;
    private LibraryController library;
    /** The book whose collected passages are being loaded for the reading screen, if any. */
    private BookSpine readingRequest;
    private JFrame readingFrame;
    private Container mainContentPane;
    private Dimension mainWindowSize;
    private Point mainWindowLocation;
    private boolean mainWindowResizable;
    private ReadingPanel readingPanel;
    private Timer readingTransition;

    private final java.util.List<SoundPlayer> ownedSounds=new java.util.ArrayList<>();

    private Runnable sound(Runnable supplied,String resource){
        if(supplied!=null)return supplied;
        SoundPlayer player=new SoundPlayer(resource);
        ownedSounds.add(player);
        return player::play;
    }

    public void releaseSoundsWith(JFrame frame){
        frame.addWindowListener(new java.awt.event.WindowAdapter(){
            @Override public void windowClosing(java.awt.event.WindowEvent event){release();}
            @Override public void windowClosed(java.awt.event.WindowEvent event){release();}
            private void release(){
                addBookPanel.setPreviewEnabled(false);
                sentenceScanPanel.setPreviewEnabled(false);
                ownedSounds.forEach(SoundPlayer::close);
                ownedSounds.clear();
            }
        });
    }

    public AppShell(){this(null,null,null);}
    public AppShell(Runnable shutterSound){this(shutterSound,null,null);}
    public AppShell(Runnable shutterSound,Runnable notificationSound){this(shutterSound,notificationSound,null);}
    public AppShell(Runnable shutterSound,Runnable notificationSound,Runnable editSound) {
        this(shutterSound,notificationSound,editSound,null);
    }
    public AppShell(Runnable shutterSound,Runnable notificationSound,Runnable editSound,Runnable pageTurnSound) {
        this.pageTurnSound=sound(pageTurnSound,"sounds/booksound.wav");
        this.editSound=sound(editSound,"sounds/mixkit-scissors-cutting-paper-2378.wav");
        this.shutterSound=sound(shutterSound,"sounds/camera-shutter-click-07.wav");
        this.notificationSound=sound(notificationSound,"sounds/mixkit-cooking-bell-ding-1791.wav");
        setLayout(null);
        setPreferredSize(new Dimension(AppTheme.WIDTH,AppTheme.HEIGHT));
        content.setBounds(0,0,412,917);
        content.add(new LoginPanel(this::onKakaoLogin),"login");
        mainPanel=new MainPanel(DemoBooks.load(),this::showBookSelection);
        content.add(mainPanel,Destination.ARCHIVE.name());
        menuPanel=new MenuPanel(this::showNotifications,this::showProfile,()->{
            if(loggedIn && currentDestination==Destination.MENU)this.editSound.run();
        });
        content.add(menuPanel,Destination.MENU.name());
        addBookPanel=new AddBookPanel(()->scanBook(false),this::openBookSearch);
        addBookPanel.addUploadAction(()->scanBook(true));
        content.add(addBookPanel,Destination.ADD_BOOK.name());
        bookSearchPanel=new BookSearchPanel(()->navigate(Destination.ADD_BOOK),this::offerFoundBook,
                ()->{if(library!=null)library.openCatalogue();});
        bookSearchPanel.setSource(this::searchDemoBooks);
        content.add(bookSearchPanel,"book-search");
        sentenceScanPanel=new SentenceScanPanel(this::captureSentence,this::leaveSentenceScan);
        sentenceScanPanel.addUploadAction(this::uploadSentence);
        sentenceScanPanel.setOnSelected(this::saveRecognizedText);
        content.add(sentenceScanPanel,"sentence-scan");
        friendPanel=new FriendPanel(demoSocial,choicePopup,this::showRequestedSwap,this.pageTurnSound);
        content.add(friendPanel,Destination.FRIEND.name());
        bookSwapPanel=new BookSwapPanel(demoSocial,this::openSwapNote);
        content.add(bookSwapPanel,Destination.BOOK_SWAP.name());
        for(Destination destination:Destination.values())
            if(destination!=Destination.ARCHIVE && destination!=Destination.MENU && destination!=Destination.ADD_BOOK
                    && destination!=Destination.FRIEND && destination!=Destination.BOOK_SWAP)
                content.add(new BlankPanel(destination.label()),destination.name());
        add(content);
        navigation=new BookmarkNavigation(this::navigate);
        navigation.setBounds(0,750,412,167);navigation.setVisible(false);
        add(navigation,0);
        selectionPopup=new BookSelectionPopup(this::openReading,this::openSentenceScan,this::askRemoveBook,
                this::dismissBookSelection);
        selectionPopup.setBounds(0,0,412,917);selectionPopup.setVisible(false);
        add(selectionPopup,0);
        notificationPopup=new NotificationPopup(this::dismissMenuPopups,this.notificationSound);
        notificationPopup.setSource(()->social.notices(),(notice,accept)->social.answer(notice,accept));
        profilePopup=new ProfilePopup(this::dismissMenuPopups,this::logout,menuPanel::setProfilePhoto);
        for(JPanel popup:new JPanel[]{notificationPopup,profilePopup}){
            popup.setBounds(0,0,412,917);popup.setVisible(false);add(popup,0);
        }
        scanPopup=new ScanConfirmationPopup(this::dismissScanConfirmation,()->{
            if(library!=null){library.confirm();return;}
            dismissScanConfirmation();navigate(Destination.ARCHIVE);
        });
        scanPopup.setBounds(0,0,412,917);scanPopup.setVisible(false);add(scanPopup,0);
        choicePopup.setBounds(0,0,412,917);choicePopup.setVisible(false);add(choicePopup,0);
        screens.show(content,"login");
    }

    public void navigate(Destination destination) {
        if(!loggedIn) return;
        dismissMenuPopups();dismissScanConfirmation();selectionPopup.setVisible(false);menuPanel.resetHover();
        sentenceScanPanel.reset();readingRequest=null;
        bookSearching=false;bookSearchPanel.reset();
        addBookPanel.setPreviewEnabled(destination==Destination.ADD_BOOK && useDesktopCamera());
        sentenceScanPanel.setPreviewEnabled(false);
        currentDestination=destination;
        screens.show(content,destination.name());
        if(destination==Destination.FRIEND)friendPanel.reload();
        if(destination==Destination.BOOK_SWAP)bookSwapPanel.reload();
        navigation.setDestination(destination);navigation.setSentenceCaptureLayout(false);
        navigation.setVisible(true);
        if(library!=null)library.cameraScreen(destination==Destination.ADD_BOOK);
    }

    private void openSentenceScan(BookSpine book){
        if(!loggedIn || currentDestination!=Destination.ARCHIVE)return;
        dismissMenuPopups();dismissScanConfirmation();selectionPopup.setVisible(false);readingRequest=null;
        sentenceScanPanel.setBook(book);
        sentenceScanPanel.setPreviewEnabled(useDesktopCamera());
        screens.show(content,"sentence-scan");
        navigation.setDestination(Destination.ARCHIVE);navigation.setSentenceCaptureLayout(true);navigation.setVisible(true);
        sentenceScanPanel.requestFocusInWindow();repaint();
        if(library!=null)library.cameraScreen(true);
    }
    private void uploadSentence(){
        if(!loggedIn || sentenceScanPanel.selectedBook()==null || sentenceScanPanel.isCaptured())return;
        if(library!=null && library.hostPicksPage()){
            sentenceScanPanel.showCaptured();
            library.uploadPage();
        }else if(sentenceScanPanel.choosePhoto()){
            sentenceScanPanel.recognizePhoto();
        }
    }
    private void saveRecognizedText(String text){
        BookSpine book=sentenceScanPanel.selectedBook();
        if(book==null)return;
        sentenceScanPanel.setSaveAvailable(false,"저장 중이에요");
        Runnable failed=()->{
            sentenceScanPanel.setSaveAvailable(true,"다시 저장하세요");
            JOptionPane.showMessageDialog(this,"문장을 저장하지 못했어요.");
        };
        if(library!=null){library.saveSelectedText(book,text,()->showCollected(book),failed);return;}
        try{archivefever.model.ReadingDocument.appendCollected(book.id(),text);showCollected(book);}
        catch(java.io.IOException e){failed.run();}
    }
    private void captureSentence(){
        if(!loggedIn || sentenceScanPanel.selectedBook()==null)return;
        // The same button: "scan." photographs the page, then as "save." it saves the picked lines.
        if(sentenceScanPanel.isCaptured()){
            if(sentenceScanPanel.hasRecognizedText())sentenceScanPanel.reviewRecognizedText();
            else if(library!=null)library.savePassage();
            return;
        }
        // Connected, the desktop can always take the passage typed in, as it did before it had a camera:
        // when no photo can be taken (no camera, no FFmpeg), "save." then asks for it.
        boolean typeInstead=library!=null && sentenceScanPanel.cameraUnavailable();
        if(useDesktopCamera() && !typeInstead){
            byte[] photo=sentenceScanPanel.snapshot();
            if(photo!=null && sentenceScanPanel.displayCapture(photo)){
                shutterSound.run();sentenceScanPanel.recognizePhoto(photo,library!=null);
            }
            return;
        }
        shutterSound.run();sentenceScanPanel.showCaptured();repaint();
        if(library!=null)library.pageCaptured();
    }
    /** Back on the sentence screen: from a page under review to the camera for another photo, otherwise to the shelf. */
    private void leaveSentenceScan(){
        BookSpine book=sentenceScanPanel.selectedBook();
        if(library==null || book==null || !sentenceScanPanel.isCaptured()){navigate(Destination.ARCHIVE);return;}
        sentenceScanPanel.setBook(book);repaint();
        library.cameraScreen(true);
    }
    /** A collected passage has been saved: the book's reading page shows it among the others. */
    private void showCollected(BookSpine book){navigate(Destination.ARCHIVE);openReading(book);}

    private boolean useDesktopCamera(){return !embedded && (library==null || library.usesDesktopCamera());}
    private void scanBook(boolean upload){
        if(!loggedIn || currentDestination!=Destination.ADD_BOOK || scanPopup.isVisible())return;
        if(upload && library==null){
            if(addBookPanel.choosePhoto()){
                JOptionPane.showMessageDialog(this,"사진을 선택했어요. 도서를 찾으려면 서버 연결이 필요해요.");
                addBookPanel.clearPhoto();
            }
            return;
        }
        byte[] photo=null;
        if(!upload && useDesktopCamera()){
            photo=addBookPanel.snapshot();
            if(photo==null || !addBookPanel.displayCapture(photo))return;
            if(library==null){
                shutterSound.run();
                JOptionPane.showMessageDialog(this,"촬영했어요. 도서를 찾으려면 서버 연결이 필요해요.");addBookPanel.clearPhoto();return;
            }
        }
        addBookPanel.setPreviewEnabled(false);
        scanPopup.resetResult();
        if(!upload)shutterSound.run();
        scanPopup.setVisible(true);scanPopup.requestFocusInWindow();repaint();
        if(library!=null)library.scanStarted(upload,photo);
    }
    private void dismissScanConfirmation(){
        if(library!=null)library.cancel();
        boolean reviewing=scanPopup.isVisible();
        scanPopup.setVisible(false);addBookPanel.clearPhoto();repaint();
        // Back from reviewing a scan to the camera screen: the live preview returns. The search has no camera.
        if(reviewing && currentDestination==Destination.ADD_BOOK && !bookSearching)addBookPanel.setPreviewEnabled(useDesktopCamera());
        if(reviewing && library!=null && currentDestination==Destination.ADD_BOOK && !bookSearching)library.cameraScreen(true);
    }
    /** The other way to add a book: by its title, for a book whose barcode is not to hand. */
    private void openBookSearch(){
        if(!loggedIn || currentDestination!=Destination.ADD_BOOK || scanPopup.isVisible())return;
        bookSearching=true;
        screens.show(content,"book-search");
        bookSearchPanel.open();repaint();
        if(library!=null)library.cameraScreen(false);
    }
    /** A book picked from the search goes the way a scanned one does: shown, then confirmed onto the shelf. */
    private void offerFoundBook(BookSearchPanel.Found found){
        if(!bookSearching || scanPopup.isVisible())return;
        scanPopup.resetResult();
        scanPopup.setVisible(true);scanPopup.requestFocusInWindow();repaint();
        if(library!=null)library.offerFound(found.isbn13());
    }
    /** Without a server there is no catalogue: the search finds among the demo books, all of them on the shelf already. */
    private java.util.List<BookSearchPanel.Found> searchDemoBooks(String words){
        String wanted=words.toLowerCase(java.util.Locale.ROOT);
        return DemoBooks.load().stream().filter(book->book.title().toLowerCase(java.util.Locale.ROOT).contains(wanted))
                .map(book->new BookSearchPanel.Found(book.id(),book.title(),"","",true)).toList();
    }
    private void askRemoveBook(BookSpine book){
        selectionPopup.setVisible(false);
        choicePopup.ask("remove this book?","수집한 문장과 밑줄·메모도 함께 지워져요.","yes","no",()->removeBook(book),null);
    }
    private void removeBook(BookSpine book){
        if(library!=null){library.removeBook(book,mainPanel::showNotice);return;}
        // On demo data the book just leaves the shelf.
        mainPanel.setBooks(mainPanel.books().stream().filter(other->!other.id().equals(book.id())).toList());
    }
    /** Runs the add-book flow and the shelf against the server; without this they stay on demo data. */
    public void connect(LibraryController controller){
        library=controller;
        controller.bind(mainPanel,scanPopup,()->{dismissScanConfirmation();navigate(Destination.ARCHIVE);});
        controller.bindSentences(sentenceScanPanel,this::showCollected);
        bookSearchPanel.setSource(controller::findBooks);
    }
    /** Runs friends, book swaps and notifications against the server; without this they stay on demo data. */
    public void connectSocial(Social server){
        social=server;
        friendPanel.setSocial(server);bookSwapPanel.setSocial(server);notificationPopup.resetSession();
    }

    private void showNotifications(){
        if(!loggedIn || currentDestination!=Destination.MENU || notificationPopup.isVisible())return;
        notificationSound.run();
        dismissMenuPopups();menuPanel.resetHover();
        notificationPopup.reload();
        notificationPopup.setVisible(true);
        notificationPopup.requestFocusInWindow();repaint();
    }
    private void showProfile(){
        if(!loggedIn || currentDestination!=Destination.MENU)return;
        dismissMenuPopups();menuPanel.resetHover();profilePopup.setVisible(true);
        profilePopup.requestFocusInWindow();repaint();
    }
    private void dismissMenuPopups(){
        notificationPopup.setVisible(false);profilePopup.setVisible(false);choicePopup.setVisible(false);repaint();
    }
    private void dismissChoice(){choicePopup.setVisible(false);repaint();}
    private void showRequestedSwap(){bookSwapPanel.showNewest();navigate(Destination.BOOK_SWAP);}
    private void openSwapNote(BookSwap swap,SwapRecord record){
        ReadingPanel panel=new ReadingPanel(record.document(),swap.bookTitle(),swap.author(),
                record.comments(),record.memoAuthor(),this::returnToArchive);
        panel.readingText().setPlaceholder(record.emptyNotice());
        showReading(panel);
    }
    public DemoSocial demoSocial(){return demoSocial;}
    private void logout(){
        dismissMenuPopups();dismissScanConfirmation();selectionPopup.setVisible(false);menuPanel.resetHover();
        sentenceScanPanel.reset();readingRequest=null;
        friendPanel.reset();bookSwapPanel.reset();
        if(library!=null){library.cameraScreen(false);library.signOut();}
        notificationPopup.resetSession();loggedIn=false;currentDestination=null;
        navigation.setDestination(null);navigation.setVisible(false);
        screens.show(content,"login");repaint();
    }

    public Destination currentDestination() {return currentDestination;}

    /**
     * For a window whose size belongs to its host (a browser display): the reading screen
     * then takes over the window as it is, instead of resizing it.
     */
    public void setEmbedded(boolean embedded) {this.embedded=embedded;}

    public boolean isReading() {return readingPanel!=null;}

    public boolean isExpandedMode() {return readingPanel!=null && readingPanel.isExpandedMode();}

    public boolean isReadingTransitionRunning() {
        return readingTransition!=null && readingTransition.isRunning();
    }

    public void animateReadingSnap(JFrame frame,boolean expanded) {
        if(readingPanel==null || isReadingTransitionRunning())return;
        Dimension start=frame.getSize(),target=readingWindowSize(frame,expanded);
        ReadingPanel panel=readingPanel;
        boolean changingMode=expanded!=panel.isExpandedMode();
        if(!changingMode && start.equals(target))return;
        if(changingMode)panel.beginTransition(expanded);
        long began=System.nanoTime();
        readingTransition=new Timer(15,event->{
            Timer timer=(Timer)event.getSource();
            if(!frame.isDisplayable() || readingPanel!=panel) {
                timer.stop();panel.finishTransition();return;
            }
            double t=Math.min(1,(System.nanoTime()-began)/300_000_000.0);
            // Smooth acceleration/deceleration, with no abrupt start or stop.
            double eased=t*t*t*(t*(t*6-15)+10);
            frame.setSize((int)Math.round(start.width+(target.width-start.width)*eased),
                    (int)Math.round(start.height+(target.height-start.height)*eased));
            if(changingMode)panel.setTransitionProgress((float)eased);
            if(t>=1) {
                timer.stop();panel.finishTransition();
                frame.revalidate();frame.repaint();
            }
        });
        readingTransition.start();
    }

    public static boolean expandedModeForWidth(int contentWidth) {
        return expandedModeForWidth(contentWidth,ReadingPanel.PORTRAIT_WIDTH+12);
    }

    public static boolean expandedModeForWidth(int contentWidth,int threshold) {
        return contentWidth>=threshold;
    }

    public boolean expandedModeAfterResize(JFrame frame) {
        Insets insets=frame.getInsets();
        int portrait=readingWindowSize(frame,false).width-insets.left-insets.right;
        int expanded=readingWindowSize(frame,true).width-insets.left-insets.right;
        return expandedModeAfterResize(frame.getContentPane().getWidth(),portrait,expanded,isExpandedMode());
    }

    public static boolean expandedModeAfterResize(int width,int portrait,int expanded,boolean wasExpanded) {
        if(expanded<=portrait+1) return false;
        // Each layout has its own trigger, so a small resize works both ways
        // without the programmatic snap immediately switching back again.
        return wasExpanded ? width>expanded-12 : width>=Math.min(expanded,portrait+12);
    }

    public static Dimension readingWindowSize(JFrame frame,boolean expanded) {
        GraphicsConfiguration display=frame.getGraphicsConfiguration();
        Rectangle bounds=display==null?new Rectangle(Toolkit.getDefaultToolkit().getScreenSize())
                :display.getBounds();
        Insets screenInsets=display==null?new Insets(0,0,0,0)
                :Toolkit.getDefaultToolkit().getScreenInsets(display);
        Insets windowInsets=frame.getInsets();
        int availableWidth=Math.max(1,bounds.width-screenInsets.left-screenInsets.right
                -windowInsets.left-windowInsets.right-48);
        int availableHeight=Math.max(1,bounds.height-screenInsets.top-screenInsets.bottom
                -windowInsets.top-windowInsets.bottom-48);
        int designWidth=expanded?ReadingPanel.EXPANDED_WIDTH:ReadingPanel.PORTRAIT_WIDTH;
        int designHeight=expanded?ReadingPanel.EXPANDED_HEIGHT:ReadingPanel.PORTRAIT_HEIGHT;
        int maxWidth=expanded?1024:ReadingPanel.PORTRAIT_WIDTH;
        int maxHeight=expanded?720:800;
        double scale=Math.min(1,Math.min((double)Math.min(maxWidth,availableWidth)/designWidth,
                (double)Math.min(maxHeight,availableHeight)/designHeight));
        int width=(int)Math.round(designWidth*scale);
        int height=(int)Math.round(designHeight*scale);
        return new Dimension(width+windowInsets.left+windowInsets.right,
                height+windowInsets.top+windowInsets.bottom);
    }

    private void showBookSelection(BookSpine book) {
        selectionPopup.setBook(book);
        selectionPopup.setVisible(true);
        selectionPopup.requestFocusInWindow();
        repaint();
    }

    private void openReading(BookSpine book) {
        if(library==null){
            try{
                String text=archivefever.model.ReadingDocument.collectedText(book.id());
                if(!text.isEmpty()){
                    showReading(new ReadingPanel(book.id()+":collected",book.title(),"",text,java.util.List.of(),"",this::returnToArchive));
                    return;
                }
            }catch(java.io.IOException e){JOptionPane.showMessageDialog(this,"저장한 문장을 읽지 못했어요.");}
            showReading(new ReadingPanel(book,this::returnToArchive));return;
        }
        // Connected: the page shows the passages the reader has collected from this book.
        readingRequest=book;
        library.loadReading(book,reading->{
            if(readingRequest!=book)return;
            readingRequest=null;
            ReadingPanel panel=new ReadingPanel(reading.document(),book.title(),reading.author(),
                    java.util.List.of(),"",this::returnToArchive);
            ReadingText text=panel.readingText();
            text.setPlaceholder(reading.notice());
            // With no tool in hand, a press on a sentence is for the passage itself: to correct it, or delete it.
            // Either way the page is then read again from the server.
            text.setSentenceAction(sentence->library.editPassage(book,reading.page(),sentence,()->openReading(book),text::showNotice));
            if(readingPanel==null)showReading(panel);else replaceReading(panel);
        });
    }

    /** Puts a page read afresh in the place of the one showing, as after a passage on it was corrected. */
    private void replaceReading(ReadingPanel next) {
        JFrame frame=readingFrame;
        next.setExpandedMode(readingPanel.isExpandedMode());
        readingPanel.finishTransition();
        installReadingPage(frame,next);
        frame.revalidate();
        frame.repaint();
    }

    private void showReading(ReadingPanel panel) {
        Window window=SwingUtilities.getWindowAncestor(this);
        if(!(window instanceof JFrame frame)) return;
        selectionPopup.setVisible(false);
        readingFrame=frame;
        mainContentPane=frame.getContentPane();
        mainWindowSize=frame.getSize();
        mainWindowLocation=frame.getLocation();
        mainWindowResizable=frame.isResizable();
        if(!embedded)frame.setResizable(true);
        installReadingPage(frame,panel);
        if(!embedded)frame.setSize(readingWindowSize(frame,false));
        frame.revalidate();
        frame.repaint();
    }

    private void installReadingPage(JFrame frame,ReadingPanel panel) {
        panel.readingText().setPageTurnSound(pageTurnSound);
        readingPanel=panel;
        frame.setContentPane(panel);
    }

    private void returnToArchive() {
        if(readingFrame==null) return;
        // A page being read again for this screen has nowhere to go any more.
        readingRequest=null;
        JFrame frame=readingFrame;
        if(readingTransition!=null){readingTransition.stop();readingTransition=null;}
        readingPanel.finishTransition();
        frame.setContentPane(mainContentPane);
        if(!embedded) {
            frame.setResizable(mainWindowResizable);
            frame.setSize(mainWindowSize);
            frame.setLocation(mainWindowLocation);
        }
        frame.revalidate();
        frame.repaint();
        readingPanel=null;
        readingFrame=null;
        mainContentPane=null;
        mainWindowSize=null;
        mainWindowLocation=null;
    }

    private void dismissBookSelection() {
        readingRequest=null;
        selectionPopup.setVisible(false);
        repaint();
    }

    private void onKakaoLogin() {
        // Without a server everyone is let straight in, on demo data.
        if(library==null){signedIn("");return;}
        library.signIn(this::signedIn);
    }

    /**
     * Someone is signed in: through the login button, or because the host (the web page)
     * had already signed them in before starting this UI.
     * @param name the name they go by, shown in the profile
     */
    public void signedIn(String name) {
        String handle=System.getProperty(archivefever.app.Backend.HANDLE_PROPERTY,"");
        profilePopup.setUser(name,handle.isEmpty()?"":"@"+handle);
        loggedIn=true;
        navigate(Destination.ARCHIVE);
    }
}
