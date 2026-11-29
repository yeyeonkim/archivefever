package archivefever.ui.screens;

import archivefever.ui.components.SceneImages;
import archivefever.ui.theme.*;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;

/** Visual camera shell. No device access, preview, recognition or network request. */
public class CameraScanPanel extends JPanel {
    /**
     * The opening of the camera illustration's display, in design coordinates. A host with a
     * real camera shows its live preview exactly here, over the blank display.
     */
    public static final Rectangle DISPLAY=new Rectangle(52,141,272,369);
    public static final int DISPLAY_CORNER=8;
    private final BufferedImage wallpaper=AppTheme.image("images/addbook/wallpaper.png");
    private final BufferedImage camera=AppTheme.image("images/addbook/camera-frame.png");
    private final JLabel title=new JLabel("",SwingConstants.CENTER);
    private final JButton primaryAction;

    protected CameraScanPanel(String heading,String accessibleName,Runnable onScan){
        setLayout(null);setBackground(Color.BLACK);
        title.setText(heading);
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
        button.addActionListener(e->action.run());
        return button;
    }
    private JButton upload;
    private BufferedImage uploaded;
    public void addUploadAction(Runnable action){
        upload=textAction("upload.","이미지 업로드",action);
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
    public void clearPhoto(){uploaded=null;photoPath=null;repaint();}
    public boolean choosePhoto(){
        JFileChooser picker=new JFileChooser();
        picker.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("사진 (JPEG, PNG)", "jpg","jpeg","png"));
        if(picker.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return false;
        try{
            BufferedImage image=javax.imageio.ImageIO.read(picker.getSelectedFile());
            if(image==null)throw new java.io.IOException();
            uploaded=image;
            photoPath=picker.getSelectedFile().toPath().toAbsolutePath();
            repaint();
            return true;
        }catch(java.io.IOException e){
            JOptionPane.showMessageDialog(this,"사진을 열 수 없어요.");
            return false;
        }
    }
    protected void setHeading(String heading,Color color){title.setText(heading);title.setForeground(color);}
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
        if(uploaded!=null){
            g.clip(new java.awt.geom.RoundRectangle2D.Double(DISPLAY.x,DISPLAY.y,DISPLAY.width,DISPLAY.height,16,16));
            Rectangle bounds=photoBounds();
            g.drawImage(uploaded,bounds.x,bounds.y,bounds.width,bounds.height,null);
        }
        g.dispose();
    }
}
