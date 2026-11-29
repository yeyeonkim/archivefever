package archivefever.ui.components;

import archivefever.ui.theme.AppTheme;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;

/** Keeps the design canvas intact while scaling both rendering and mouse input. */
public final class ScaledAppView extends JPanel {
    private final JComponent app;
    private final JComponent input = new JPanel();
    private double scale;
    private Component hovered;
    private Component pressed;
    private Component clickTarget;
    /** Whether the app is drawn through a picture of the view's own; see {@link #paintChildren}. */
    private boolean throughPicture = true;
    /** What the app was last drawn into, kept: it is the view's size at the display's resolution. */
    private BufferedImage canvas;

    public ScaledAppView(JComponent app, double scale) {
        this.app = app;
        setLayout(null);
        setBackground(app.getBackground());
        add(app);
        input.setOpaque(false);
        input.setFocusable(false);
        add(input, 0);
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mouseMoved(MouseEvent e) { updateHover(e); send(hovered,e,e.getID()); }
            @Override public void mouseEntered(MouseEvent e) { updateHover(e); }
            @Override public void mouseExited(MouseEvent e) {
                if (hovered != null) send(hovered,e,MouseEvent.MOUSE_EXITED);
                hovered = null;
                input.setCursor(Cursor.getDefaultCursor());
            }
            @Override public void mousePressed(MouseEvent e) {
                updateHover(e);
                pressed = hovered;
                clickTarget = pressed;
                send(pressed,e,e.getID());
            }
            @Override public void mouseDragged(MouseEvent e) {
                updateHover(e);
                send(pressed,e,e.getID());
            }
            @Override public void mouseReleased(MouseEvent e) {
                updateHover(e);
                Component target = pressed;
                pressed = null;
                send(target,e,e.getID());
                // A click may have changed the current screen.
                updateHover(e);
            }
            @Override public void mouseClicked(MouseEvent e) {
                // A button may open a modal on release. Finish the click on the
                // original target, never on the newly opened modal underneath.
                Component target=clickTarget;
                clickTarget=null;
                send(target,e,e.getID());
                updateHover(e);
            }
        };
        input.addMouseListener(mouse);
        input.addMouseMotionListener(mouse);
        input.addMouseWheelListener(this::sendWheel);
        setScale(scale);
    }

    public void setScale(double scale) {
        if (!Double.isFinite(scale) || scale <= 0 || scale > 1)
            throw new IllegalArgumentException("Scale must be in (0, 1]");
        this.scale = scale;
        setPreferredSize(new Dimension((int)Math.ceil(AppTheme.WIDTH*scale),
                (int)Math.ceil(AppTheme.HEIGHT*scale)));
        revalidate();
        repaint();
    }

    public double scale() { return scale; }

    @Override public void doLayout() {
        app.setBounds(0,0,AppTheme.WIDTH,AppTheme.HEIGHT);
        input.setBounds(0,0,getWidth(),getHeight());
    }

    /**
     * Whether to draw the app through a picture of the view's own (the default) or straight
     * onto what the view is painted on. The browser page paints its stage through a buffer
     * of its own already, and there one more copy of the screen per frame is not free.
     */
    public void setPaintsThroughPicture(boolean throughPicture) {
        this.throughPicture = throughPicture;
        canvas = null;
        repaint();
    }

    /**
     * Draws the app shrunk. On the desktop it is drawn into a picture of the view's own, at
     * the display's resolution, which is then put on the window in one piece. Drawn straight
     * onto the window, parts of the app came out unshrunk, over the top of the screen, with
     * Windows display scaling at 125%: Swing double-buffers some components by itself and
     * copies their pixels to the window as if nothing were scaled.
     */
    @Override protected void paintChildren(Graphics graphics) {
        if (!throughPicture) {
            Graphics2D g = (Graphics2D)graphics.create();
            g.scale(scale,scale);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            app.paint(g);
            g.dispose();
            return;
        }
        AffineTransform display = ((Graphics2D)graphics).getTransform();
        double sx = display.getScaleX(), sy = display.getScaleY();
        int width = Math.max(1,(int)Math.ceil(getWidth()*sx)), height = Math.max(1,(int)Math.ceil(getHeight()*sy));
        if (canvas == null || canvas.getWidth() != width || canvas.getHeight() != height)
            canvas = new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB_PRE);
        Rectangle clip = graphics.getClipBounds();
        if (clip == null) clip = new Rectangle(0,0,getWidth(),getHeight());
        Graphics2D g = canvas.createGraphics();
        g.scale(sx,sy);
        g.clip(clip);
        g.setComposite(AlphaComposite.Clear);
        g.fill(clip);
        g.setComposite(AlphaComposite.SrcOver);
        g.scale(scale,scale);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        app.paint(g);
        g.dispose();
        Graphics2D out = (Graphics2D)graphics.create();
        // Pixel for pixel: the picture is already at the display's resolution.
        out.scale(1/sx,1/sy);
        out.drawImage(canvas,0,0,null);
        out.dispose();
    }

    // Descendant animations must repaint through the scaled coordinate system.
    @Override protected boolean isPaintingOrigin() { return true; }
    @Override public void paintImmediately(int x,int y,int width,int height) {
        super.paintImmediately(0,0,getWidth(),getHeight());
    }

    private Component targetAt(MouseEvent event) {
        int x=(int)Math.floor(event.getX()/scale);
        int y=(int)Math.floor(event.getY()/scale);
        if(x<0 || y<0 || x>=AppTheme.WIDTH || y>=AppTheme.HEIGHT) return null;
        return SwingUtilities.getDeepestComponentAt(app,x,y);
    }

    private void updateHover(MouseEvent event) {
        Component next = targetAt(event);
        if(next != hovered) {
            if(hovered != null) send(hovered,event,MouseEvent.MOUSE_EXITED);
            hovered = next;
            if(hovered != null) send(hovered,event,MouseEvent.MOUSE_ENTERED);
        }
        input.setCursor(hovered == null ? Cursor.getDefaultCursor() : hovered.getCursor());
    }

    private void sendWheel(MouseWheelEvent event) {
        Component target=targetAt(event);
        while(target!=null && target.getMouseWheelListeners().length==0) target=target==app?null:target.getParent();
        if(target==null) return;
        Point point=SwingUtilities.convertPoint(app,
                (int)Math.floor(event.getX()/scale),
                (int)Math.floor(event.getY()/scale),target);
        target.dispatchEvent(new MouseWheelEvent(target,event.getID(),event.getWhen(),event.getModifiersEx(),
                point.x,point.y,event.getXOnScreen(),event.getYOnScreen(),event.getClickCount(),event.isPopupTrigger(),
                event.getScrollType(),event.getScrollAmount(),event.getWheelRotation(),event.getPreciseWheelRotation()));
        repaint();
    }

    private void send(Component target, MouseEvent event, int id) {
        if(target == null) return;
        Point point=SwingUtilities.convertPoint(app,
                (int)Math.floor(event.getX()/scale),
                (int)Math.floor(event.getY()/scale),target);
        target.dispatchEvent(new MouseEvent(target,id,event.getWhen(),event.getModifiersEx(),
                point.x,point.y,event.getXOnScreen(),event.getYOnScreen(),
                event.getClickCount(),event.isPopupTrigger(),event.getButton()));
        repaint();
    }
}
