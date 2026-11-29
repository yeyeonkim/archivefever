package archivefever.ui.components;

import archivefever.ui.theme.AppTheme;
import archivefever.ui.theme.AppFonts;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;

public final class ProfilePopup extends PaperPopup {
    private final Path file=Path.of(System.getProperty("user.home"),".archivefever","profile.png");
    private final Consumer<BufferedImage> onSave;
    private final JLabel nameLabel, handleLabel;
    private BufferedImage saved;
    private final BufferedImage original=AppTheme.image("images/menu/id-card.png").getSubimage(78,50,564,631);

    public ProfilePopup(Runnable dismiss,Runnable logout,Consumer<BufferedImage> onSave){
        super(new Rectangle(51,267,311,384),dismiss);
        this.onSave=onSave;
        label("profile",51,273,311,34,24,true);
        separator(300,true);
        JPanel preview=new JPanel(){
            @Override protected void paintComponent(Graphics graphics){
                Graphics2D g=(Graphics2D)graphics.create();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                SceneImages.cover(g,saved==null?original:saved,0,0,getWidth(),getHeight());
                if(saved==null){g.setColor(Color.BLACK);g.fillRect(3,35,52,11);}
                g.dispose();
            }
        };
        preview.setBounds(166,324,82,93);
        add(preview);
        JButton edit=paperAction("Edit profile photo","프로필 사진 변경",134,420,146,28,this::choose);
        edit.setFont(AppFonts.typewriter(15));
        edit.setForeground(new Color(0x0099ff));
        for(int y:new int[]{444,492,540})separator(y,false);
        label("NAME:",66,461,49,26,15,false);
        nameLabel=label("",115,461,231,26,15,false);
        nameLabel.getAccessibleContext().setAccessibleName("로그인한 사용자");
        label("ID:",66,509,49,26,15,false);
        handleLabel=label("",115,509,231,26,15,false);
        handleLabel.getAccessibleContext().setAccessibleName("내 아이디");
        paperAction("logout","로그아웃",166,602,84,35,logout);
        if(Files.isRegularFile(file)){
            try{saved=ImageIO.read(file.toFile());}
            catch(IOException ignored){/* Use the default portrait. */}
            if(saved!=null)onSave.accept(saved);
        }
    }

    public void setUser(String name){
        setUser(name,"");
    }

    public void setUser(String name,String handle){
        String shown=name==null?"":name;
        boolean korean=shown.codePoints().anyMatch(c->Character.UnicodeScript.of(c)==Character.UnicodeScript.HANGUL);
        nameLabel.setFont(korean?AppFonts.body(15):AppFonts.typewriter(15));
        nameLabel.setText(shown);
        handleLabel.setText(handle==null?"":handle);
    }

    private void choose(){
        JFileChooser chooser=new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("사진 (PNG, JPEG, GIF)", "png","jpg","jpeg","gif"));
        if(chooser.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return;
        try{
            BufferedImage source=ImageIO.read(chooser.getSelectedFile());
            if(source==null)throw new IOException();
            BufferedImage cropped=new BufferedImage(564,631,BufferedImage.TYPE_INT_RGB);
            Graphics2D g=cropped.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0,0,564,631);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            SceneImages.cover(g,source,0,0,564,631);
            g.dispose();
            store(cropped);
        }catch(IOException ex){JOptionPane.showMessageDialog(this,"사진 파일을 읽을 수 없어요.");}
    }

    private void store(BufferedImage photo){
        try{
            Files.createDirectories(file.getParent());
            Path temp=Files.createTempFile(file.getParent(),"portrait-", ".png");
            try{
                if(!ImageIO.write(photo,"png",temp.toFile()))throw new IOException();
                Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING);
            }finally{Files.deleteIfExists(temp);}
            saved=photo;
            onSave.accept(saved);
            repaint();
        }catch(IOException ex){JOptionPane.showMessageDialog(this,"사진을 저장할 수 없어요.");}
    }

}
