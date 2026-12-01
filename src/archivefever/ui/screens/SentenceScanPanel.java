package archivefever.ui.screens;

import archivefever.model.BookSpine;
import archivefever.ui.theme.AppFonts;
import javax.swing.*;
import java.awt.event.*;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.BitSet;
import archivefever.host.DesktopPageOcr.Line;

/** Capture/review UI only: reading the page's text and saving sentences is the host's work. */
public final class SentenceScanPanel extends CameraScanPanel {
    private BookSpine book;
    private boolean captured;
    private List<Line> lines=List.of();
    private final BitSet selected=new BitSet();
    private int anchor=-1;
    private boolean selecting;
    private final JLabel progress=new JLabel("글자를 읽는 중…",SwingConstants.CENTER);
    public boolean hasRecognizedText(){return !lines.isEmpty();}

    public void recognizePhoto(){recognizePhoto(null,false);}
    /**
     * Reads the text on the photo showing, away from the event thread.
     * @param capture the camera's photo; null for the one chosen from disk
     * @param typeOnFailure whether a page whose text cannot be read stays on screen, for "save." to ask
     *        for the passage typed in instead of starting over
     */
    public void recognizePhoto(byte[] capture,boolean typeOnFailure){
        var image=selectedPhoto();
        var path=selectedPhotoPath();
        showCaptured();
        progress.setText("글자를 읽는 중…");
        progress.setVisible(true);
        setSaveAvailable(false,"글자를 읽고 있어요");
        new SwingWorker<List<Line>,Void>(){
            protected List<Line> doInBackground() throws Exception {
                if(capture!=null){
                    var temp=java.nio.file.Files.createTempFile("archivefever-page-", ".jpg");
                    try{
                        java.nio.file.Files.write(temp,capture);
                        return archivefever.host.DesktopPageOcr.read(temp,image.getWidth(),image.getHeight());
                    }finally{java.nio.file.Files.deleteIfExists(temp);}
                }
                return archivefever.host.DesktopPageOcr.read(path,image.getWidth(),image.getHeight());
            }
            protected void done(){
                if(selectedPhoto()!=image)return;
                progress.setVisible(false);
                try{lines=get();}catch(Exception ex){
                    if(typeOnFailure)offerTyping();else reportFailure("글자 인식에 실패했어요. 사진을 다시 선택해 주세요.");
                    return;
                }
                if(lines.isEmpty()){
                    if(typeOnFailure)offerTyping();else reportFailure("글자를 찾지 못했어요. 더 선명한 사진을 골라 주세요.");
                    return;
                }
                progress.setText("사진에서 저장할 줄을 선택하세요");
                progress.setVisible(true);
                repaint();
            }
        }.execute();
    }

    private void reportFailure(String message){
        setBook(book);
        JOptionPane.showMessageDialog(this,message);
    }
    /** The text could not be read: the photo stays to read from, and "save." asks for the passage typed in. */
    private void offerTyping(){
        setSaveAvailable(true,"Type the passage in");
        JOptionPane.showMessageDialog(this,"Could not read the text on the page. Press save. to type the passage in.");
    }

    private Rectangle2D lineBounds(Line line){
        Rectangle display=photoBounds(), box=line.pixels();
        double sx=(double)display.width/selectedPhoto().getWidth();
        double sy=(double)display.height/selectedPhoto().getHeight();
        return new Rectangle2D.Double(display.x+box.x*sx,display.y+box.y*sy,box.width*sx,box.height*sy);
    }

    private int lineAt(Point point){
        for(int i=0;i<lines.size();i++)if(lineBounds(lines.get(i)).contains(point))return i;
        return -1;
    }

    private void updateSelection(int end){
        if(anchor<0 || end<0)return;
        selected.set(Math.min(anchor,end),Math.max(anchor,end)+1,selecting);
        setSaveAvailable(!selected.isEmpty(),"선택한 글줄 저장");
        repaint();
    }

    @Override protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics);
        if(selected.isEmpty())return;
        Graphics2D g=(Graphics2D)graphics.create();
        g.clip(new java.awt.geom.RoundRectangle2D.Double(DISPLAY.x,DISPLAY.y,DISPLAY.width,DISPLAY.height,16,16));
        g.setColor(new Color(90,184,218,85));
        selected.stream().forEach(i->g.fill(lineBounds(lines.get(i))));
        g.dispose();
    }

    private void selectForSave(){
        String picked=selected.stream().mapToObj(i->lines.get(i).text())
                .collect(java.util.stream.Collectors.joining(" "));
        if(picked.isEmpty())return;
        JTextArea review=new JTextArea(picked,7,32);
        review.setLineWrap(true);review.setWrapStyleWord(true);
        if(JOptionPane.showConfirmDialog(this,new JScrollPane(review),"문장 확인 및 저장",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION
                && !review.getText().isBlank())onSelected.accept(review.getText().strip());
    }
    private java.util.function.Consumer<String> onSelected;
    public void setOnSelected(java.util.function.Consumer<String> action){onSelected=action;}
    public void reviewRecognizedText(){selectForSave();}
    public SentenceScanPanel(Runnable capture,Runnable returnToArchive){
        super("Archive sentence","문장 촬영",capture);
        MouseAdapter picker=new MouseAdapter(){
            public void mousePressed(MouseEvent e){
                if(!SwingUtilities.isLeftMouseButton(e))return;
                anchor=lineAt(e.getPoint());
                if(anchor>=0){selecting=!selected.get(anchor);updateSelection(anchor);}
            }
            public void mouseDragged(MouseEvent e){updateSelection(lineAt(e.getPoint()));}
            public void mouseReleased(MouseEvent e){anchor=-1;}
        };
        addMouseListener(picker);addMouseMotionListener(picker);
        progress.setFont(AppFonts.body(16));
        progress.setBounds(56,676,300,30);
        progress.setVisible(false);
        add(progress);
        configureAction("scan.","문장 촬영",AppFonts.typewriter(30),true);
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),"return");
        getActionMap().put("return",new AbstractAction(){
            @Override public void actionPerformed(ActionEvent e){returnToArchive.run();}
        });
    }
    public void setBook(BookSpine book){reset();this.book=java.util.Objects.requireNonNull(book);}
    public BookSpine selectedBook(){return book;}
    public boolean isCaptured(){return captured;}
    public void showCaptured(){
        captured=true;showUpload(false);
        configureAction("save.","문장 저장",AppFonts.typewriter(30),false);
        setActionHint("인식된 문장이 있어야 저장할 수 있어요");
    }
    /** After a capture: whether save can be pressed, with a hint saying why not or what to do first. */
    public void setSaveAvailable(boolean available,String hint){
        if(!captured)return;
        configureAction("save.","문장 저장",AppFonts.typewriter(30),available);setActionHint(hint);
    }
    public void reset(){
        progress.setVisible(false);lines=List.of();selected.clear();anchor=-1;book=null;captured=false;clearPhoto();showUpload(true);
        configureAction("scan.","문장 촬영",AppFonts.typewriter(30),true);setActionHint(null);
    }
}
