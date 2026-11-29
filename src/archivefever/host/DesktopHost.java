package archivefever.host;

import archivefever.api.LibraryApi;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Desktop stand-in for the phone: a barcode photo is picked from disk instead of taken,
 * a passage is typed in instead of read off a page photo, and Kakao sign-in happens in the
 * computer's own browser.
 */
public final class DesktopHost implements HostBridge {
    /** How long a Kakao sign-in in the browser is waited for before it is given up. */
    static final Duration KAKAO_WAIT=Duration.ofMinutes(5);
    /** The title of the sign-in windows, the one that waits for the browser among them. */
    public static final String SIGN_IN_TITLE="Archive Fever 로그인";
    private static final SecureRandom RANDOM=new SecureRandom();
    private final LibraryApi api;
    private final Consumer<URI> browser;

    public DesktopHost(LibraryApi api) {this(api,DesktopHost::browse);}

    /** @param browser opens an address in a browser; the system's own, outside tests */
    public DesktopHost(LibraryApi api,Consumer<URI> browser) {this.api=api;this.browser=browser;}

    @Override public void startScan(String scanId) {
        SwingUtilities.invokeLater(()->{
            JFileChooser chooser=new JFileChooser();
            chooser.setDialogTitle("바코드 사진 선택");
            chooser.setFileFilter(new FileNameExtensionFilter("사진 (jpg, png)","jpg","jpeg","png"));
            File photo=chooser.showOpenDialog(null)==JFileChooser.APPROVE_OPTION?chooser.getSelectedFile():null;
            Thread worker=new Thread(()->send(scanId,photo),"desktop-scan-upload");
            worker.setDaemon(true);worker.start();
        });
    }

    private void send(String scanId,File photo) {
        try {
            if(photo==null)api.cancelScan(scanId);
            else api.uploadPhoto(scanId,photo.getName(),Files.readAllBytes(photo.toPath()));
        } catch(IOException e) {
            // The UI is polling the scan; cancelling tells it to stop waiting for a photo.
            try {api.cancelScan(scanId);} catch(IOException ignored) {}
        }
    }

    @Override public void savePassage(String isbn13,Consumer<PassageResult> done) {
        JTextArea text=new JTextArea(6,30);
        text.setLineWrap(true);text.setWrapStyleWord(true);
        JTextField page=new JTextField(5);
        JPanel pageRow=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));
        pageRow.add(new JLabel("쪽수 (비워 둘 수 있음)  "));pageRow.add(page);
        JPanel form=new JPanel(new BorderLayout(0,8));
        form.add(new JScrollPane(text),BorderLayout.CENTER);form.add(pageRow,BorderLayout.SOUTH);
        if(JOptionPane.showConfirmDialog(null,form,"수집할 문장 입력",JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION) {done.accept(PassageResult.CANCELLED);return;}
        String passage=text.getText().strip();
        if(passage.isEmpty()) {done.accept(PassageResult.NOTHING_PICKED);return;}
        Integer number;
        try {number=page.getText().isBlank()?null:Integer.valueOf(page.getText().strip());}
        catch(NumberFormatException e) {done.accept(PassageResult.FAILED);return;}
        Thread worker=new Thread(()->{
            PassageResult result;
            try {api.addPassage(isbn13,number,passage);result=PassageResult.SAVED;}
            catch(IOException | RuntimeException e) {result=PassageResult.FAILED;}
            PassageResult outcome=result;
            SwingUtilities.invokeLater(()->done.accept(outcome));
        },"desktop-passage-save");
        worker.setDaemon(true);worker.start();
    }

    @Override public void editPassage(String isbn13,long id,Integer page,String text,Consumer<PassageResult> done) {
        JTextArea words=new JTextArea(text,6,30);
        words.setLineWrap(true);words.setWrapStyleWord(true);
        JTextField number=new JTextField(page==null?"":page.toString(),5);
        JPanel pageRow=new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));
        pageRow.add(new JLabel("쪽수 (비워 둘 수 있음)  "));pageRow.add(number);
        JPanel form=new JPanel(new BorderLayout(0,8));
        form.add(new JScrollPane(words),BorderLayout.CENTER);form.add(pageRow,BorderLayout.SOUTH);
        String[] choices={"저장","삭제","취소"};
        int chosen=JOptionPane.showOptionDialog(null,form,"수집한 문장 고치기",JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE,null,choices,choices[0]);
        if(chosen==1 && JOptionPane.showConfirmDialog(null,"이 문장과 여기에 남긴 밑줄·메모를 지울까요?","문장 삭제",
                JOptionPane.OK_CANCEL_OPTION,JOptionPane.WARNING_MESSAGE)!=JOptionPane.OK_OPTION)chosen=2;
        if(chosen!=0 && chosen!=1) {done.accept(PassageResult.CANCELLED);return;}
        boolean delete=chosen==1;
        Integer newPage;
        try {newPage=number.getText().isBlank()?null:Integer.valueOf(number.getText().strip());}
        catch(NumberFormatException e) {done.accept(PassageResult.FAILED);return;}
        String corrected=words.getText().strip();
        if(!delete && corrected.isEmpty()) {done.accept(PassageResult.NOTHING_PICKED);return;}
        Thread worker=new Thread(()->{
            PassageResult result;
            try {
                if(delete)api.deletePassage(isbn13,id);else api.updatePassage(isbn13,id,newPage,corrected);
                result=delete?PassageResult.DELETED:PassageResult.SAVED;
            } catch(IOException | RuntimeException e) {result=PassageResult.FAILED;}
            PassageResult outcome=result;
            SwingUtilities.invokeLater(()->done.accept(outcome));
        },"desktop-passage-edit");
        worker.setDaemon(true);worker.start();
    }

    /**
     * Signs in the way the server offers: with Kakao in the computer's browser, or by name
     * on a server without a Kakao key. Where both are offered the person picks.
     */
    @Override public void signIn(Consumer<String> done) {
        background("desktop-sign-in",()->{
            LibraryApi.SignInOptions options;
            try {options=api.signInOptions();}
            catch(IOException | RuntimeException e) {warn("서버에 연결하지 못했습니다. 서버 주소와 서버가 켜져 있는지 확인해 주세요.\n("+e.getMessage()+")");return;}
            SwingUtilities.invokeLater(()->{
                if(options.kakao() && options.byName()) {
                    String[] choices={"카카오로 로그인","이름으로 로그인","취소"};
                    int chosen=JOptionPane.showOptionDialog(null,"어떻게 로그인할까요?",SIGN_IN_TITLE,JOptionPane.DEFAULT_OPTION,
                            JOptionPane.PLAIN_MESSAGE,null,choices,choices[0]);
                    if(chosen==0)signInWithKakao(done);
                    else if(chosen==1)signInByName(done);
                } else if(options.kakao())signInWithKakao(done);
                else if(options.byName())signInByName(done);
                else warn("이 서버는 로그인을 받지 않습니다.");
            });
        });
    }

    private void signInByName(Consumer<String> done) {
        String typed=JOptionPane.showInputDialog(null,"로그인할 이름 (영문 소문자·숫자 2~20자)",SIGN_IN_TITLE,JOptionPane.PLAIN_MESSAGE);
        if(typed==null || typed.isBlank())return;
        background("desktop-sign-in",()->{
            try {
                LibraryApi.User user=api.signInByName(typed.strip());
                SwingUtilities.invokeLater(()->signedIn(user,done));
            } catch(IOException | RuntimeException e) {
                warn("로그인하지 못했습니다. 이름을 확인해 주세요.\n("+e.getMessage()+")");
            }
        });
    }

    /**
     * Kakao sign-in needs a browser. The app listens on this computer's loopback address,
     * where nothing from outside reaches, and has the browser start the sign-in naming that
     * port and a random nonce. Once the person has signed in, the server sends the browser
     * back to the app with a one-time grant, which the app trades for its own session.
     * Meanwhile a small window waits, with the address to open by hand and a way to give up.
     */
    private void signInWithKakao(Consumer<String> done) {
        String nonce=randomWord();
        HttpServer listener;
        try {listener=HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(),0),0);}
        catch(IOException e) {warn("로그인을 기다릴 수 없습니다.\n("+e.getMessage()+")");return;}
        String start=api.kakaoSignInForDesktop(listener.getAddress().getPort(),nonce);

        JTextField address=new JTextField(start);address.setEditable(false);
        JPanel message=new JPanel(new BorderLayout(0,8));
        message.add(new JLabel("<html>브라우저에서 카카오 로그인을 마쳐 주세요.<br>"
                +"브라우저가 열리지 않으면 아래 주소를 복사해 브라우저에 붙여 넣으세요.</html>"),BorderLayout.NORTH);
        message.add(address,BorderLayout.CENTER);
        JOptionPane pane=new JOptionPane(message,JOptionPane.PLAIN_MESSAGE,JOptionPane.DEFAULT_OPTION,null,new Object[]{"취소"});
        JDialog waiting=pane.createDialog(SIGN_IN_TITLE);
        waiting.setModal(false);

        AtomicBoolean over=new AtomicBoolean();
        Timer timeout=new Timer((int)KAKAO_WAIT.toMillis(),null);
        ExecutorService handlers=Executors.newSingleThreadExecutor(work->{
            Thread thread=new Thread(work,"desktop-sign-in-listener");thread.setDaemon(true);return thread;
        });
        // Ends the wait, whichever way it ends; on the event thread.
        Runnable finish=()->{
            timeout.stop();waiting.dispose();
            // Stopped from a thread of its own: it waits for the answer just sent to the browser to go out.
            background("desktop-sign-in-stop",()->{listener.stop(1);handlers.shutdown();});
        };
        timeout.setRepeats(false);
        timeout.addActionListener(e->{
            if(!over.compareAndSet(false,true))return;
            finish.run();
            warn("로그인을 너무 오래 기다려서 그만뒀습니다. 다시 눌러 주세요.");
        });
        // "취소", or the window closed: the value changes from its starting one.
        pane.addPropertyChangeListener(JOptionPane.VALUE_PROPERTY,e->{
            if(e.getNewValue()!=JOptionPane.UNINITIALIZED_VALUE && over.compareAndSet(false,true))finish.run();
        });

        listener.setExecutor(handlers);
        listener.createContext("/signed-in",exchange->{
            Map<String,String> answer=query(exchange.getRequestURI().getRawQuery());
            // Only the answer to this attempt counts; anything else that finds the port is turned away.
            if(!nonce.equals(answer.get("nonce"))) {reply(exchange,404,"알 수 없는 요청입니다.","");return;}
            if(!over.compareAndSet(false,true)) {
                reply(exchange,409,"이 로그인은 이미 끝났습니다.","Archive Fever에서 다시 로그인해 주세요.");return;
            }
            String grant=answer.get("grant");
            reply(exchange,200,grant!=null?"Archive Fever에 로그인했습니다.":"로그인하지 못했습니다.",
                    grant!=null?"이 창을 닫고 Archive Fever로 돌아가세요.":"Archive Fever로 돌아가 다시 시도해 주세요.");
            SwingUtilities.invokeLater(finish);
            if(grant==null) {warn("카카오 로그인을 마치지 못했습니다. 다시 시도해 주세요.");return;}
            try {
                LibraryApi.User user=api.claimDesktopSignIn(grant);
                SwingUtilities.invokeLater(()->{signedIn(user,done);bringAppToFront();});
            } catch(IOException | RuntimeException e) {
                warn("로그인하지 못했습니다. 다시 시도해 주세요.\n("+e.getMessage()+")");
            }
        });
        listener.start();
        timeout.start();
        waiting.setVisible(true);
        browser.accept(URI.create(start));
    }

    /** What every way of signing in ends with. */
    private static void signedIn(LibraryApi.User user,Consumer<String> done) {
        // Marks made while reading are kept apart for each person on this computer.
        System.setProperty("archivefever.notes.dir",java.nio.file.Path.of(System.getProperty("user.home"),
                ".archivefever","notes",user.id()).toString());
        // Shown in the profile, for telling friends who to look for.
        System.setProperty("archivefever.handle",user.handle()==null?"":user.handle());
        done.accept(user.nickname());
    }

    /** After signing in in the browser, the app comes back in front of it. */
    private static void bringAppToFront() {
        for(Frame frame:Frame.getFrames())if(frame.isVisible()) {frame.toFront();frame.requestFocus();}
    }

    private static void reply(HttpExchange exchange,int status,String heading,String text) throws IOException {
        byte[] page=("<!doctype html><html lang=\"ko\"><head><meta charset=\"utf-8\"><title>Archive Fever</title></head>"
                +"<body style=\"font-family:sans-serif;text-align:center;margin-top:20vh\"><h2>"+heading+"</h2><p>"+text+"</p></body></html>")
                .getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type","text/html; charset=utf-8");
        exchange.sendResponseHeaders(status,page.length);
        try(OutputStream out=exchange.getResponseBody()) {out.write(page);}
    }

    private static Map<String,String> query(String raw) {
        Map<String,String> values=new HashMap<>();
        if(raw==null)return values;
        for(String pair:raw.split("&")) {
            int equals=pair.indexOf('=');
            if(equals>0)values.put(URLDecoder.decode(pair.substring(0,equals),StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(equals+1),StandardCharsets.UTF_8));
        }
        return values;
    }

    private static String randomWord() {
        byte[] bytes=new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static void warn(String message) {
        SwingUtilities.invokeLater(()->JOptionPane.showMessageDialog(null,message,"Archive Fever",JOptionPane.WARNING_MESSAGE));
    }

    private static void background(String name,Runnable work) {
        Thread worker=new Thread(work,name);
        worker.setDaemon(true);worker.start();
    }

    @Override public void signOut() {
        Thread worker=new Thread(()->{
            // Offline, the session simply runs out on the server by itself.
            try {api.signOut();} catch(IOException | RuntimeException ignored) {}
        },"desktop-sign-out");
        worker.setDaemon(true);worker.start();
    }

    @Override public void openUrl(String url) {browser.accept(URI.create(url));}

    private static void browse(URI address) {
        try {
            if(Desktop.isDesktopSupported())Desktop.getDesktop().browse(address);
        } catch(IOException | RuntimeException e) {
            // No browser available; a link simply does nothing, and sign-in shows the address to open by hand.
        }
    }
}
