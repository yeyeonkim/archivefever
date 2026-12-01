package archivefever.ui.screens;

import archivefever.ui.components.SceneImages;
import archivefever.ui.theme.*;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;

/** Camera preview and photo selection shared by the scan screens. */
public class CameraScanPanel extends JPanel {
    /**
     * The opening of the camera illustration's display, in design coordinates. A host with a
     * real camera shows its live preview exactly here, over the blank display.
     */
    public static final Rectangle DISPLAY=new Rectangle(52,141,272,369);
    public static final int DISPLAY_CORNER=8;
    private final BufferedImage wallpaper=AppTheme.image("images/addbook/wallpaper.png");
    private final BufferedImage camera=AppTheme.image("images/addbook/camera-frame.png");
    private final JButton primaryAction;

    protected CameraScanPanel(String heading,String accessibleName,Runnable onScan){
        addHierarchyListener(event->{
            if((event.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED)!=0)syncCamera();
        });
        setLayout(null);setBackground(Color.BLACK);
        JLabel title=new JLabel(heading,SwingConstants.CENTER);
        title.setBounds(20,25,372,45);title.setFont(AppFonts.heading(36));title.setForeground(AppColors.BROWN);add(title);
        JButton scan=textAction("scan.",accessibleName,onScan);
        primaryAction=scan;add(scan);layoutActions();
    }
    /** An underlined word under the camera that does something when pressed, as "scan." does. */
    protected static JButton textAction(String text,String accessibleName,Runnable action){
        JButton button=new JButton(text){
            @Override protected void paintComponent(Graphics graphics){
                Graphics2D g=(Graphics2D)graphics.create();
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setFont(getFont());FontMetrics fm=g.getFontMetrics();
                int x=(getWidth()-fm.stringWidth(getText()))/2;
                int baseline=(getHeight()-fm.getHeight())/2+fm.getAscent();
                g.setColor(isEnabled()?Color.BLACK:new Color(0x666666));g.drawString(getText(),x,baseline);
                g.setStroke(new BasicStroke(.65f));g.drawLine(x,baseline+2,x+fm.stringWidth(getText()),baseline+2);
                if(hasFocus())g.drawRect(1,1,getWidth()-3,getHeight()-3);
                g.dispose();
            }
        };
        button.setFont(AppFonts.headingRegular(30));
        button.setOpaque(false);button.setBorder(null);
        button.setContentAreaFilled(false);button.setFocusPainted(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.getAccessibleContext().setAccessibleName(accessibleName);
        button.addActionListener(ignored->action.run());
        return button;
    }
    private archivefever.host.DesktopWebcam webcam;
    private boolean cameraEnabled;
    private final Timer refresh=new Timer(100,ignored->repaint(DISPLAY));
    public void setPreviewEnabled(boolean enabled){
        cameraEnabled=enabled;
        syncCamera();
    }
    private void syncCamera(){
        if(cameraEnabled && isShowing() && uploaded==null){
            if(webcam==null){webcam=new archivefever.host.DesktopWebcam();refresh.start();}
        }else if(webcam!=null){
            refresh.stop();webcam.close();webcam=null;paintedFrame=null;
        }
    }
    private archivefever.host.DesktopWebcam.Frame paintedFrame;
    public byte[] snapshot(){
        if(paintedFrame!=null && webcam!=null && webcam.latest()!=null)return paintedFrame.jpeg();
        JOptionPane.showMessageDialog(this,webcam==null?"Check the camera preview.":webcam.status());
        return null;
    }
    /** Whether no photo can come from the camera: none is running, or it stopped before giving a frame. */
    public boolean cameraUnavailable(){
        return webcam==null || (webcam.latest()==null && webcam.stopped());
    }
    private JButton upload;
    private BufferedImage uploaded;
    public void addUploadAction(Runnable action){
        upload=textAction("upload.","Upload image",action);
        upload.setFont(primaryAction.getFont());
        add(upload);
        layoutActions();
    }
    public void showUpload(boolean visible){
        if(upload!=null)upload.setVisible(visible);
        layoutActions();
    }

    private void layoutActions(){
        int primaryWidth=actionWidth(primaryAction);
        boolean paired=upload!=null && upload.isVisible();
        int uploadWidth=paired?actionWidth(upload):0;
        int gap=12;
        int totalWidth=primaryWidth+(paired?gap+uploadWidth:0);
        int x=(AppTheme.WIDTH-totalWidth)/2;
        primaryAction.setBounds(x,716,primaryWidth,48);
        if(paired)upload.setBounds(x+primaryWidth+gap,716,uploadWidth,48);
    }

    private static int actionWidth(JButton action){
        return action.getFontMetrics(action.getFont()).stringWidth(action.getText())+16;
    }
    private java.nio.file.Path photoPath;
    protected java.nio.file.Path selectedPhotoPath(){return photoPath;}
    public BufferedImage selectedPhoto(){return uploaded;}
    public void clearPhoto(){uploaded=null;photoPath=null;syncCamera();repaint();}
    public boolean displayCapture(byte[] jpeg){
        try{
            var image=javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(jpeg));
            if(image==null)throw new java.io.IOException();
            uploaded=image;photoPath=null;syncCamera();repaint();return true;
        }catch(java.io.IOException ex){JOptionPane.showMessageDialog(this,"Could not read the captured photo.");return false;}
    }
    public boolean choosePhoto(){
        JFileChooser picker=new JFileChooser();
        picker.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Photos (JPEG, PNG)", "jpg","jpeg","png"));
        if(picker.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return false;
        try{
            BufferedImage image=javax.imageio.ImageIO.read(picker.getSelectedFile());
            if(image==null)throw new java.io.IOException();
            uploaded=image;syncCamera();
            photoPath=picker.getSelectedFile().toPath().toAbsolutePath();
            repaint();
            return true;
        }catch(java.io.IOException e){
            JOptionPane.showMessageDialog(this,"Could not open the photo.");
            return false;
        }
    }
    protected void configureAction(String text,String name,Font font,boolean enabled){
        primaryAction.setText(text);primaryAction.setFont(font);primaryAction.setEnabled(enabled);
        primaryAction.getAccessibleContext().setAccessibleName(name);
        layoutActions();
    }
    protected void setActionHint(String hint){primaryAction.setToolTipText(hint);}
    protected Rectangle photoBounds(){
        double scale=Math.min((double)DISPLAY.width/uploaded.getWidth(),(double)DISPLAY.height/uploaded.getHeight());
        int width=(int)Math.round(uploaded.getWidth()*scale), height=(int)Math.round(uploaded.getHeight()*scale);
        return new Rectangle(DISPLAY.x+(DISPLAY.width-width)/2,DISPLAY.y+(DISPLAY.height-height)/2,width,height);
    }
    @Override protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        SceneImages.cover(g,wallpaper,-175,-108,736,1308);
        // Blank camera preview instead of the reference design's example book photo.
        g.setColor(Color.BLACK);g.fillRect(29,138,347,501);
        g.drawImage(camera,-197,80,806,650,null);
        if(webcam!=null && uploaded==null){
            paintedFrame=webcam.latest();
            if(paintedFrame!=null){
                g.clip(new java.awt.geom.RoundRectangle2D.Double(DISPLAY.x,DISPLAY.y,DISPLAY.width,DISPLAY.height,16,16));
                g.drawImage(paintedFrame.image(),DISPLAY.x,DISPLAY.y,DISPLAY.width,DISPLAY.height,null);
            }else{
                g.setColor(Color.WHITE);g.setFont(AppFonts.body(13));
                String status=webcam.status();
                g.drawString(status,DISPLAY.x+(DISPLAY.width-g.getFontMetrics().stringWidth(status))/2,DISPLAY.y+DISPLAY.height/2);
            }
        }
        if(uploaded!=null){
            g.clip(new java.awt.geom.RoundRectangle2D.Double(DISPLAY.x,DISPLAY.y,DISPLAY.width,DISPLAY.height,16,16));
            Rectangle bounds=photoBounds();
            g.drawImage(uploaded,bounds.x,bounds.y,bounds.width,bounds.height,null);
        }
        g.dispose();
    }
}
