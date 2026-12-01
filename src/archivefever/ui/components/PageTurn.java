package archivefever.ui.components;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.function.Consumer;

/**
 * A binder page being turned, drawn over the whole screen it lies on. The page swings on
 * the edge by the rings, toward the reader, its free edge ahead of the rest so that it
 * bows. It is drawn as narrow upright strips, each turned by its own angle: Swing has no
 * 3D, and this is how the Figma page was made too.
 *
 * <p>Turning back a day lifts the shown page off what is under it. Turning forward brings
 * the newer page back over the shown one, from where it lay turned.
 */
public final class PageTurn extends JComponent {
    private static final int STRIPS=28;
    /** How far a drag goes for a whole turn, and how much of one lets the page go over by itself. */
    private static final float DRAG_FOR_TURN=360, ENOUGH=.25f;
    private static final float STRETCH=.12f, SHADOW=.3f;
    private final Rectangle sheet;
    private final Consumer<Boolean> finished;
    private final Timer settle=new Timer(16,e->settleStep());
    private BufferedImage turning, under, paper;
    private boolean older, turnedOver;
    /** 0: the page lies on the right, as shown; 1: it has gone over to the left. */
    private float progress, target;

    /**
     * @param sheet where the paper lies, in this component's coordinates
     * @param finished runs once the page comes to rest: true when it went over, false when it fell back
     */
    public PageTurn(Rectangle sheet,Consumer<Boolean> finished) {
        this.sheet=new Rectangle(sheet);this.finished=finished;
        setOpaque(false);setVisible(false);
    }

    public boolean isTurning() {return isVisible();}

    /**
     * Picks up a page.
     * @param older true to turn back a day, false to bring the newer day back
     * @param shown what is written on the page shown, on clear ground
     * @param neighbor the same for the day being turned to; null while it is still coming
     * @param paper the bare sheet the writing lies on
     */
    public void start(boolean older,BufferedImage shown,BufferedImage neighbor,BufferedImage paper) {
        settle.stop();
        this.older=older;this.paper=paper;
        this.turning=older?withPaper(shown):neighbor==null?paper:withPaper(neighbor);
        this.under=older?neighbor:shown;
        progress=target=older?0:1;
        setVisible(true);repaint();
    }

    /** The day being turned to, once it has come. */
    public void setNeighbor(BufferedImage neighbor) {
        if(!isTurning())return;
        if(older)under=neighbor;else turning=withPaper(neighbor);
        repaint();
    }

    /** Follows a finger that has moved this far sideways since it picked the page up. */
    public void drag(int dx) {
        if(!isTurning())return;
        settle.stop();
        float moved=Math.max(0,Math.min(1,(older?-dx:dx)/DRAG_FOR_TURN));
        progress=older?moved:1-moved;
        repaint();
    }

    /** Lets go of the page: past a quarter of the way it goes over, otherwise it falls back. */
    public void release() {
        if(!isTurning())return;
        float done=older?progress:1-progress;
        boolean over=done>=ENOUGH;
        settleTo(over==older?1:0);
    }

    /** Turns the page all the way by itself, as a date link does. */
    public void complete() {if(isTurning())settleTo(older?1:0);}

    /** Puts the page down where it was without saying so, for a screen that is being reset. */
    public void stop() {settle.stop();setVisible(false);turning=under=null;}

    private void settleTo(float end) {
        target=end;turnedOver=older?end==1:end==0;
        settle.restart();
    }

    private void settleStep() {
        progress+=(target-progress)*.24f;
        if(Math.abs(target-progress)<.004f) {
            progress=target;settle.stop();setVisible(false);turning=under=null;
            finished.accept(turnedOver);
            return;
        }
        repaint();
    }

    private BufferedImage withPaper(BufferedImage writing) {
        BufferedImage page=new BufferedImage(sheet.width,sheet.height,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=page.createGraphics();
        if(paper!=null)g.drawImage(paper,0,0,sheet.width,sheet.height,null);
        if(writing!=null)g.drawImage(writing,0,0,null);
        g.dispose();
        return page;
    }

    /** How far a strip has turned: the free edge leads, the strip by the rings lags behind. */
    private static double angle(float progress,float across) {
        return Math.PI*Math.pow(progress,1+.8*(1-across));
    }

    @Override protected void paintComponent(Graphics graphics) {
        if(turning==null)return;
        Graphics2D g=(Graphics2D)graphics.create();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        // Bare paper over what the binder shows, then the day under the turned page.
        if(paper!=null)g.drawImage(paper,sheet.x,sheet.y,null);
        if(under!=null)g.drawImage(under,sheet.x,sheet.y,null);
        double strip=(double)sheet.width/STRIPS, x=sheet.x, rightmost=sheet.x;
        double[] xs=new double[STRIPS+1];
        double[] angles=new double[STRIPS];
        xs[0]=x;
        for(int i=0;i<STRIPS;i++) {
            angles[i]=angle(progress,(i+.5f)/STRIPS);
            x+=strip*Math.cos(angles[i]);xs[i+1]=x;
            rightmost=Math.max(rightmost,x);
        }
        // The lifted page shades the one under it along its free edge.
        if(rightmost<sheet.x+sheet.width-1) {
            int edge=(int)Math.round(rightmost);
            Graphics2D shade=(Graphics2D)g.create();shade.clipRect(sheet.x,sheet.y,sheet.width,sheet.height);
            shade.setPaint(new GradientPaint(edge,0,new Color(0,0,0,(int)(70*Math.sin(Math.PI*progress))),edge+46,0,new Color(0,0,0,0)));
            shade.fillRect(edge,sheet.y,46,sheet.height);shade.dispose();
        }
        for(int i=0;i<STRIPS;i++) {
            double turned=angles[i], lift=Math.sin(turned);
            int height=(int)Math.round(sheet.height*(1+STRETCH*lift));
            int top=sheet.y-(height-sheet.height)/2;
            int from=(int)Math.floor(xs[i]), to=(int)Math.floor(xs[i+1]);
            int source=(int)Math.round(i*strip), sourceEnd=(int)Math.round((i+1)*strip);
            boolean front=Math.cos(turned)>=0;
            // One pixel more on the far side, so that rounding leaves no seams.
            if(front)to++;else to--;
            Graphics2D piece=(Graphics2D)g.create();
            if(front) {
                piece.drawImage(turning,from,top,to,top+height,source,0,sourceEnd,sheet.height,null);
                piece.setColor(new Color(0f,0f,0f,(float)(SHADOW*turned/Math.PI)));
            } else {
                // The back of the sheet, coming down flat on the left, fades as it lands.
                float showing=(float)Math.max(0,Math.min(1,(Math.PI-turned)/(.3*Math.PI)));
                piece.setComposite(AlphaComposite.SrcOver.derive(showing));
                if(paper!=null)piece.drawImage(paper,from,top,to,top+height,source,0,sourceEnd,sheet.height,null);
                piece.setColor(new Color(0f,0f,0f,.12f+(float)(.1*lift)));
            }
            piece.fillRect(Math.min(from,to),top,Math.abs(to-from),height);
            piece.dispose();
        }
        g.dispose();
    }
}
