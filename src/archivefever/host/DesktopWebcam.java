package archivefever.host;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/** A local video-only stream. One reader owns the process for one visit to a camera screen. */
public final class DesktopWebcam implements AutoCloseable {
    public record Frame(byte[] jpeg, BufferedImage image) {}
    private volatile Frame latest;
    private volatile String status="Connecting to camera…";
    private volatile boolean closed;
    private volatile boolean stopped;
    private Process process;

    public DesktopWebcam(){
        Thread reader=new Thread(this::read,"desktop-camera");
        reader.setDaemon(true);
        reader.start();
    }

    public Frame latest(){return latest;}
    public String status(){return status;}
    /** Whether the stream has ended: the camera could not be opened, or it went away. No more frames come. */
    public boolean stopped(){return stopped;}

    private synchronized Process launch(List<String> args,boolean diagnostics) throws IOException{
        if(closed)throw new IOException("closed");
        ProcessBuilder builder=new ProcessBuilder(args);
        if(diagnostics)builder.redirectErrorStream(true);
        else builder.redirectError(ProcessBuilder.Redirect.DISCARD);
        process=builder.start();
        return process;
    }

    private void read(){
        String executable="ffmpeg";
        try{
            String os=System.getProperty("os.name").toLowerCase(Locale.ROOT);
            boolean swiftCamera=false;
            List<String> input;
            if(os.contains("mac")){
                for(String path:List.of("/opt/homebrew/bin/ffmpeg","/usr/local/bin/ffmpeg"))
                    if(Files.isExecutable(Path.of(path))){executable=path;break;}
                swiftCamera=executable.equals("ffmpeg");
                input=List.of("-f","avfoundation","-framerate","30","-i","default:none");
            }else if(os.contains("win")){
                Process devices=launch(List.of(executable,"-hide_banner","-list_devices","true","-f","dshow","-i","dummy"),true);
                String listing=new String(devices.getInputStream().readAllBytes(),StandardCharsets.UTF_8);
                var match=Pattern.compile("\"([^\"\\r\\n]+)\" \\(video\\)").matcher(listing);
                if(!match.find())throw new IOException("no camera");
                input=List.of("-f","dshow","-i","video="+match.group(1));
            }else input=List.of("-f","v4l2","-i","/dev/video0");
            List<String> args=new ArrayList<>(List.of(executable,"-nostdin","-loglevel","error"));
            args.addAll(input);
            args.addAll(List.of("-an","-vf","fps=10,crop=min(iw\\,ih*272/369):min(ih\\,iw*369/272)",
                    "-c:v","mjpeg","-q:v","3","-f","mpjpeg","pipe:1"));
            Process camera=launch(swiftCamera?List.of("/usr/bin/swift","-"):args,false);
            if(swiftCamera){
                try(InputStream source=archivefever.ui.theme.AppTheme.resource("camera/preview.swift");
                    OutputStream script=camera.getOutputStream()){source.transferTo(script);}
            }
            try(InputStream in=new BufferedInputStream(camera.getInputStream())){
                int length=0;
                for(String line;!closed && (line=line(in))!=null;){
                    if(line.startsWith("Content-length:") || line.startsWith("Content-Length:"))
                        length=Integer.parseInt(line.substring(15).strip());
                    if(!line.isEmpty() || length==0)continue;
                    if(length<0 || length>16*1024*1024)throw new IOException("invalid camera frame");
                    byte[] jpeg=in.readNBytes(length);
                    if(jpeg.length!=length)break;
                    BufferedImage image=ImageIO.read(new ByteArrayInputStream(jpeg));
                    if(image!=null)latest=new Frame(jpeg,image);
                    length=0;
                }
            }
            status="Check camera permissions and connection.";
        }catch(Exception ex){
            status=ex instanceof IOException && ex.getMessage()!=null && ex.getMessage().contains("Cannot run program")
                    ?"Install FFmpeg and reopen the camera.":"Check camera permissions and connection.";
        }finally{
            latest=null;
            stopped=true;
            synchronized(this){if(process!=null)process.destroyForcibly();}
        }
    }
    private static String line(InputStream in) throws IOException{
        StringBuilder s=new StringBuilder();
        for(int c;(c=in.read())!=-1;){
            if(c=='\n')return s.toString();
            if(c!='\r')s.append((char)c);
            if(s.length()>2048)throw new IOException("invalid camera headers");
        }
        return null;
    }
    @Override public synchronized void close(){
        closed=true;
        if(process!=null)process.destroyForcibly();
        latest=null;
    }
}
