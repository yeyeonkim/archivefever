import archivefever.api.ApiClient;
import archivefever.api.LibraryApi;
import archivefever.host.DesktopHost;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Kakao sign-in on the desktop, through the computer's browser, against a small in-process
 * server that answers like the Archive Fever backend. The browser is played by a stand-in
 * that is handed the address to open and then goes where the server would send it.
 */
public class DesktopSignInSmokeTest {
    private static final String GRANT="grant-from-the-server", SESSION="s3ss10n";
    /** What the app handed in as grants, in order. */
    private static final List<String> claims=new CopyOnWriteArrayList<>();
    /** The session cookie the last request for the signed-in user came with. */
    private static volatile String sessionSeen;
    /** What the app asked the browser to open. */
    private static final BlockingQueue<URI> opened=new LinkedBlockingQueue<>();
    private static final HttpClient browser=HttpClient.newHttpClient();

    public static void main(String[] args) {
        try {run();System.exit(0);}
        catch(Throwable error) {error.printStackTrace();System.exit(1);}
    }

    private static void run() throws Exception {
        HttpServer server=fakeServer();
        String base="http://127.0.0.1:"+server.getAddress().getPort();
        ApiClient client=new ApiClient(base);
        DesktopHost host=new DesktopHost(new LibraryApi(client),opened::add);

        // Signing in opens the browser on the server's Kakao sign-in, for this app's port and nonce.
        CompletableFuture<String> name=new CompletableFuture<>();
        SwingUtilities.invokeAndWait(()->host.signIn(name::complete));
        URI start=opened.poll(10,TimeUnit.SECONDS);
        require(start!=null,"The browser is opened");
        require(start.toString().startsWith(base+"/auth/kakao/login?"),"On the server's Kakao sign-in: "+start);
        Map<String,String> asked=query(start);
        int port=Integer.parseInt(asked.get("desktop"));
        String nonce=asked.get("nonce");
        require(nonce!=null && nonce.matches("[A-Za-z0-9_-]{16,64}"),"With a nonce the server accepts: "+nonce);
        require(waitFor(()->waitingWindow()!=null),"A window waits for the browser");
        require(edt(()->shows(waitingWindow(),start.toString())),"It shows the address to open by hand");

        // Anything else that finds the port is turned away, and the app keeps waiting.
        require(visit(port,"grant=someone-elses&nonce=not-the-apps-nonce-000").statusCode()==404,"An answer without the app's nonce is refused");
        require(claims.isEmpty() && !name.isDone(),"... and nothing is claimed");

        // The browser comes back with the grant: the app trades it for a session.
        HttpResponse<String> back=visit(port,"grant="+GRANT+"&nonce="+nonce);
        require(back.statusCode()==200 && back.body().contains("로그인했습니다"),"The browser is told it worked: "+back.body());
        require("미나".equals(name.get(10,TimeUnit.SECONDS)),"Signed in as the Kakao member");
        require(claims.equals(List.of(GRANT)),"The grant was handed in once: "+claims);
        require(waitFor(()->waitingWindow()==null),"The waiting window goes");
        require("reader4242".equals(System.getProperty("archivefever.handle")),"The handle is there for the profile");
        client.get("/api/me");
        require(SESSION.equals(sessionSeen),"Later requests carry the session the claim set: "+sessionSeen);
        require(waitFor(()->!listening(port)),"The app stops listening once signed in");
        // A second answer finds nobody, or (over a connection the browser kept open) is told it is too late.
        HttpResponse<String> late=visit(port,"grant="+GRANT+"&nonce="+nonce);
        require(late==null || late.statusCode()==409,"A second answer is turned away: "+(late==null?"":late.statusCode()));
        require(claims.equals(List.of(GRANT)),"... and not handed in again: "+claims);

        // Giving up: "취소" closes the window and the port, and signs nobody in.
        claims.clear();
        CompletableFuture<String> second=new CompletableFuture<>();
        SwingUtilities.invokeAndWait(()->host.signIn(second::complete));
        int secondPort=Integer.parseInt(query(opened.poll(10,TimeUnit.SECONDS)).get("desktop"));
        require(waitFor(()->waitingWindow()!=null),"The window waits again");
        SwingUtilities.invokeAndWait(()->button(waitingWindow(),"취소").doClick());
        require(waitFor(()->waitingWindow()==null && !listening(secondPort)),"Cancelling closes the window and the port");
        require(!second.isDone() && claims.isEmpty(),"Nothing is signed in after cancelling");

        // A sign-in that did not work at Kakao: the browser and the app say so.
        CompletableFuture<String> third=new CompletableFuture<>();
        SwingUtilities.invokeAndWait(()->host.signIn(third::complete));
        Map<String,String> thirdAsked=query(opened.poll(10,TimeUnit.SECONDS));
        HttpResponse<String> failed=visit(Integer.parseInt(thirdAsked.get("desktop")),"error=failed&nonce="+thirdAsked.get("nonce"));
        require(failed.body().contains("로그인하지 못했습니다"),"The browser is told it did not work");
        String why="카카오 로그인을 마치지 못했습니다";
        require(waitFor(()->dialogSaying(why)!=null),"The app says the sign-in did not work");
        SwingUtilities.invokeAndWait(()->dialogSaying(why).dispose());
        require(waitFor(()->waitingWindow()==null),"... and stops waiting");
        require(!third.isDone() && claims.isEmpty(),"Nothing is signed in after a failed sign-in");

        server.stop(0);
        System.out.println("Desktop Kakao sign-in smoke test passed");
    }

    private static HttpServer fakeServer() throws IOException {
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/auth/options",exchange->answer(exchange,200,"{\"kakao\":true,\"development\":false}"));
        server.createContext("/api/auth/desktop",exchange->{
            String body=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            if(!body.contains("\""+GRANT+"\"")) {answer(exchange,400,"{\"error\":\"GRANT_INVALID\"}");return;}
            claims.add(GRANT);
            exchange.getResponseHeaders().add("Set-Cookie","AF_SESSION="+SESSION+"; Path=/; HttpOnly; SameSite=Lax");
            answer(exchange,200,"{\"id\":\"kakao4242\",\"nickname\":\"미나\",\"provider\":\"kakao\",\"handle\":\"reader4242\"}");
        });
        server.createContext("/api/me",exchange->{
            String cookie=exchange.getRequestHeaders().getFirst("Cookie");
            sessionSeen=cookie!=null && cookie.startsWith("AF_SESSION=")?cookie.substring(11):null;
            answer(exchange,200,"{\"id\":\"kakao4242\",\"nickname\":\"미나\",\"provider\":\"kakao\",\"handle\":\"reader4242\"}");
        });
        server.start();
        return server;
    }

    private static void answer(HttpExchange exchange,int status,String json) throws IOException {
        byte[] body=json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type","application/json;charset=UTF-8");
        exchange.sendResponseHeaders(status,body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    /** What the browser stand-in gets at the app's loopback address; null when nothing listens there. */
    private static HttpResponse<String> visit(int port,String query) throws Exception {
        try {
            return browser.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/signed-in?"+query)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
        } catch(ConnectException e) {return null;}
    }

    private static boolean listening(int port) {
        try {new Socket("127.0.0.1",port).close();return true;}
        catch(IOException e) {return false;}
    }

    private static Map<String,String> query(URI address) {
        Map<String,String> values=new HashMap<>();
        for(String pair:address.getRawQuery().split("&")) {
            String[] parts=pair.split("=",2);
            values.put(parts[0],URLDecoder.decode(parts[1],StandardCharsets.UTF_8));
        }
        return values;
    }

    /** The window that waits for the browser, while it is showing. */
    private static JDialog waitingWindow() {
        for(Window window:Window.getWindows())
            if(window instanceof JDialog dialog && dialog.isVisible() && DesktopHost.SIGN_IN_TITLE.equals(dialog.getTitle())
                    && button(dialog,"취소")!=null)return dialog;
        return null;
    }

    private static JDialog dialogSaying(String text) {
        for(Window window:Window.getWindows())
            if(window instanceof JDialog dialog && dialog.isVisible() && shows(dialog,text))return dialog;
        return null;
    }

    private static boolean shows(Container parent,String text) {
        if(parent==null)return false;
        for(Component child:parent.getComponents()) {
            if(child instanceof JLabel label && label.getText()!=null && label.getText().contains(text))return true;
            if(child instanceof JTextField field && text.equals(field.getText()))return true;
            if(child instanceof Container container && shows(container,text))return true;
        }
        return false;
    }

    private static AbstractButton button(Container parent,String text) {
        if(parent==null)return null;
        for(Component child:parent.getComponents()) {
            if(child instanceof AbstractButton button && text.equals(button.getText()))return button;
            if(child instanceof Container container) {AbstractButton found=button(container,text);if(found!=null)return found;}
        }
        return null;
    }

    private static <T> T edt(Supplier<T> call) throws Exception {
        AtomicReference<T> value=new AtomicReference<>();
        SwingUtilities.invokeAndWait(()->value.set(call.get()));
        return value.get();
    }

    /** Waits up to ten seconds for the condition, looked at on the event thread. */
    private static boolean waitFor(Supplier<Boolean> condition) throws Exception {
        long end=System.currentTimeMillis()+10_000;
        while(System.currentTimeMillis()<end) {
            if(Boolean.TRUE.equals(edt(condition)))return true;
            Thread.sleep(50);
        }
        return false;
    }

    private static void require(boolean value,String message) {if(!value)throw new AssertionError(message);}
}
