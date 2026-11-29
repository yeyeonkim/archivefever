package archivefever.host;

import archivefever.ui.theme.AppTheme;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.awt.Rectangle;
import archivefever.api.Json;
import java.util.concurrent.TimeUnit;

/** Recognizes a selected page locally, away from the Swing event thread. */
public final class DesktopPageOcr {
    private DesktopPageOcr() {}

    public record Line(String text, Rectangle pixels) {}
    public static List<Line> read(Path photo,int width,int height) throws IOException,InterruptedException {
        Path dir=Files.createTempDirectory("archivefever-ocr-");
        Path script=dir.resolve("page.js"), output=dir.resolve("text.txt");
        Process process=null;
        try {
            ProcessBuilder command;
            boolean mac=System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("mac");
            if(mac){
                try(InputStream resource=AppTheme.resource("ocr/page.js")) {Files.copy(resource,script);}
                command=new ProcessBuilder("/usr/bin/osascript","-l","JavaScript",script.toString(),photo.toString());
            }else{
                command=new ProcessBuilder("tesseract",photo.toString(),"stdout","-l","kor+eng","tsv");
            }
            process=command.redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if(!process.waitFor(90,TimeUnit.SECONDS) || process.exitValue()!=0)
                throw new IOException("OCR 실행에 실패했어요.");
            String data=Files.readString(output,StandardCharsets.UTF_8);
            if(!mac)return tesseractLines(data);
            List<Line> lines=new ArrayList<>();
            for(Object item:Json.list(Json.parse(data))){
                List<?> row=Json.list(item);
                Rectangle pixels=new Rectangle(scaled(row,0,width),scaled(row,1,height),
                        scaled(row,2,width),scaled(row,3,height));
                lines.add(new Line((String)row.get(4),pixels));
            }
            return lines;
        }finally{
            if(process!=null && process.isAlive())process.destroyForcibly();
            for(Path path:new Path[]{script,output,dir})Files.deleteIfExists(path);
        }
    }

    private static int scaled(List<?> row,int index,int extent){
        return (int)Math.round(((Number)row.get(index)).doubleValue()*extent);
    }

    private static List<Line> tesseractLines(String data){
        List<Line> lines=new ArrayList<>();
        String lastKey="";
        Rectangle box=null;
        StringBuilder words=new StringBuilder();
        for(String record:data.lines().toList()){
            String[] f=record.split("\t",12);
            if(f.length!=12 || !f[0].equals("5") || f[11].isBlank())continue;
            String key=String.join("/",Arrays.copyOfRange(f,1,5));
            Rectangle word=new Rectangle(Integer.parseInt(f[6]),Integer.parseInt(f[7]),
                    Integer.parseInt(f[8]),Integer.parseInt(f[9]));
            if(!key.equals(lastKey)){
                if(box!=null)lines.add(new Line(words.toString(),box));
                words.setLength(0);box=word;lastKey=key;
            }else{box.add(word);words.append(' ');}
            words.append(f[11].strip());
        }
        if(box!=null)lines.add(new Line(words.toString(),box));
        return lines;
    }
}
