package archivefever.ui.components;

import archivefever.ui.theme.AppTheme;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;

/**
 * The open binder of the friends' diary: the binder photo drawn in three slices so it
 * can be any height, and a sheet of paper on it whose content scrolls with the wheel or
 * a drag.
 */
public final class BinderPage extends JComponent {
    private static final BufferedImage PHOTO=AppTheme.image("images/social/binder.png");
    /**
     * Where the photo is cut, as in Figma: the dark margins above and below are left out, the top
     * keeps its rings, the middle stretches, the bottom keeps its corner.
     */
    private static final int TOP_START=125, TOP_END=800, MIDDLE_END=900, BOTTOM_END=1315;
    private static final int SHEET_X=90, SHEET_Y=20, SHEET_WIDTH=304, SHEET_HEIGHT=560, WHEEL_STEP=60;
    /** How far a press must move before it counts as a drag, and in which direction. */
    public static final int DRAG_START=6;
    private final JPanel sheet=new JPanel(null);
    private JComponent content;
    private int scroll, dragFrom=-1, scrollFrom, dragFromX;
    /** Whether the drag under way is up or down; a sideways one is left to whoever turns the page. */
    private Boolean upright;
    private BufferedImage paper;

    public BinderPage() {
        setLayout(null);
        sheet.setOpaque(false);sheet.setBounds(SHEET_X,SHEET_Y,SHEET_WIDTH,SHEET_HEIGHT);add(sheet);
        addMouseWheelListener(this::wheel);
        MouseAdapter drag=new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {dragFrom=e.getYOnScreen();dragFromX=e.getXOnScreen();scrollFrom=scroll;upright=null;}
            @Override public void mouseReleased(MouseEvent e) {dragFrom=-1;}
            @Override public void mouseDragged(MouseEvent e) {
                if(dragFrom<0)return;
                int dx=e.getXOnScreen()-dragFromX, dy=e.getYOnScreen()-dragFrom;
                if(upright==null) {
                    if(Math.abs(dx)<DRAG_START && Math.abs(dy)<DRAG_START)return;
                    upright=Math.abs(dy)>=Math.abs(dx);
                }
                if(upright)scrollTo(scrollFrom-dy);
            }
        };
        addMouseListener(drag);addMouseMotionListener(drag);
        sheet.addMouseListener(drag);sheet.addMouseMotionListener(drag);
    }

    /** The paper's width and height: content wider than this is cut off. */
    public static Dimension sheetSize() {return new Dimension(SHEET_WIDTH,SHEET_HEIGHT);}

    /** Where the paper lies in the binder. */
    public static Rectangle sheetBounds() {return new Rectangle(SHEET_X,SHEET_Y,SHEET_WIDTH,SHEET_HEIGHT);}

    /** The bare paper of the sheet, as the photo has it, for a page lifted off the binder. */
    public BufferedImage paper() {
        if(paper==null && getWidth()>0 && getHeight()>0) {
            BufferedImage whole=new BufferedImage(getWidth(),getHeight(),BufferedImage.TYPE_INT_ARGB);
            Graphics2D g=whole.createGraphics();paintComponent(g);g.dispose();
            paper=whole.getSubimage(SHEET_X,SHEET_Y,SHEET_WIDTH,SHEET_HEIGHT);
        }
        return paper;
    }

    /** Puts content on the sheet, scrolled to its top; its preferred height says how far it scrolls. */
    public void setContent(JComponent next) {
        if(content!=null)sheet.remove(content);
        content=next;
        if(next!=null) {
            sheet.add(next);
            for(java.awt.event.MouseListener listener:sheet.getMouseListeners())next.addMouseListener(listener);
            for(java.awt.event.MouseMotionListener listener:sheet.getMouseMotionListeners())next.addMouseMotionListener(listener);
        }
        scroll=0;layoutContent();
    }

    /** Lays the content out again after its height changed, keeping the scroll where it can. */
    public void contentChanged() {scrollTo(scroll);}

    public int scroll() {return scroll;}

    public void scrollTo(int target) {
        scroll=Math.max(0,Math.min(target,maxScroll()));
        layoutContent();
    }

    private int maxScroll() {return content==null?0:Math.max(0,content.getPreferredSize().height-SHEET_HEIGHT);}

    private void layoutContent() {
        if(content!=null)content.setBounds(0,-scroll,SHEET_WIDTH,Math.max(SHEET_HEIGHT,content.getPreferredSize().height));
        sheet.revalidate();repaint();
    }

    private void wheel(MouseWheelEvent event) {scrollTo(scroll+(int)Math.round(event.getPreciseWheelRotation()*WHEEL_STEP));}

    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D g=(Graphics2D)graphics.create();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        int width=getWidth(),height=getHeight();
        double scale=(double)width/PHOTO.getWidth();
        int top=(int)Math.round((TOP_END-TOP_START)*scale),bottom=(int)Math.round((BOTTOM_END-MIDDLE_END)*scale);
        int middle=Math.max(0,height-top-bottom);
        g.drawImage(PHOTO,0,0,width,top,0,TOP_START,PHOTO.getWidth(),TOP_END,null);
        g.drawImage(PHOTO,0,top,width,top+middle,0,TOP_END,PHOTO.getWidth(),MIDDLE_END,null);
        g.drawImage(PHOTO,0,top+middle,width,height,0,MIDDLE_END,PHOTO.getWidth(),BOTTOM_END,null);
        g.dispose();
    }
}
