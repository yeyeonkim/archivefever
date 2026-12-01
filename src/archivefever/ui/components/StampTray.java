package archivefever.ui.components;

import archivefever.model.Stamp;
import archivefever.ui.theme.AppColors;
import archivefever.ui.theme.AppFonts;
import archivefever.ui.theme.AppTheme;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The five stamps on a slip of paper, opened under a sentence. The one the user pressed
 * before is marked "yours"; pressing it again lifts it.
 */
public final class StampTray extends JComponent {
    public static final int WIDTH=295, HEIGHT=126;
    private static final int STAMP=40, FIRST_X=16, STEP=55, STAMP_Y=34;
    private static final Color STAMP_RED=new Color(155,44,44), SLIP=new Color(251,249,243), EDGE=new Color(0xD9D1C2);
    private static final Map<Stamp,BufferedImage> IMAGES=new EnumMap<>(Stamp.class);
    static {for(Stamp stamp:Stamp.values())IMAGES.put(stamp,image(stamp));}
    private final Consumer<Stamp> chosen;
    private final Runnable removed;
    private Stamp current;

    /**
     * @param chosen gets the stamp pressed, other than the user's own
     * @param removed runs when the user presses their own stamp again
     */
    public StampTray(Consumer<Stamp> chosen,Runnable removed) {
        this.chosen=chosen;this.removed=removed;
        setLayout(null);setOpaque(false);setVisible(false);setSize(WIDTH,HEIGHT);
        Stamp[] stamps=Stamp.values();
        for(int i=0;i<stamps.length;i++) {
            Stamp stamp=stamps[i];
            JButton button=new JButton();
            button.setBounds(FIRST_X+i*STEP-2,STAMP_Y-2,STAMP+4,STAMP+18);
            button.setBorder(null);button.setOpaque(false);button.setContentAreaFilled(false);button.setFocusPainted(false);
            button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            button.getAccessibleContext().setAccessibleName(stamp.name());
            button.addActionListener(e->press(stamp));
            add(button);
        }
    }

    /** The image of a stamp, as pressed on paper. */
    public static BufferedImage image(Stamp stamp) {
        return AppTheme.image("images/social/stamp-"+stamp.name().toLowerCase(Locale.ROOT).replace('_','-')+".png");
    }

    /** Shows the tray with its top left corner at the point, in its parent's coordinates. */
    public void open(Point at,Stamp current) {
        this.current=current;
        setLocation(at);setVisible(true);repaint();
    }

    public void close() {setVisible(false);}

    private void press(Stamp stamp) {
        close();
        if(stamp==current)removed.run();else chosen.accept(stamp);
    }

    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D g=(Graphics2D)graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setColor(new Color(0,0,0,28));g.fillRect(3,4,WIDTH-3,HEIGHT-4);
        g.setColor(SLIP);g.fillRect(0,0,WIDTH-3,HEIGHT-4);
        g.setColor(EDGE);g.drawRect(0,0,WIDTH-4,HEIGHT-5);
        g.setFont(AppFonts.typewriter(12.8f));g.setColor(AppColors.INK);g.drawString("choose a stamp",FIRST_X,24);
        Stamp[] stamps=Stamp.values();
        for(int i=0;i<stamps.length;i++) {
            int x=FIRST_X+i*STEP;
            g.drawImage(IMAGES.get(stamps[i]),x,STAMP_Y,STAMP,STAMP,null);
            if(stamps[i]==current) {
                g.setFont(AppFonts.typewriter(10.1f));g.setColor(STAMP_RED);
                g.drawString("yours",x+(STAMP-g.getFontMetrics().stringWidth("yours"))/2,STAMP_Y+STAMP+13);
            }
        }
        g.setFont(AppFonts.typewriter(10.1f));g.setColor(AppColors.LIGHT_BROWN);
        g.drawString("one stamp each · tap yours again to lift it",FIRST_X,HEIGHT-16);
        g.dispose();
    }
}
