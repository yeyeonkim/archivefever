package archivefever.model;

import java.time.Instant;
import java.util.List;

/**
 * One sentence on a diary page.
 * @param mine whether the user collected it; only their own can be hidden or shared again
 * @param page the book page it came from, or null
 * @param hasClip whether a picture of the picked lines can be asked for
 * @param hidden kept from friends; only the writer ever sees a hidden one
 */
public record DiaryEntry(long passageId,String authorHandle,String authorName,boolean mine,String bookTitle,
        Integer page,String text,boolean hasClip,boolean hidden,Instant createdAt,
        List<StampCount> stamps,List<DiaryComment> comments) {
    public DiaryEntry {stamps=List.copyOf(stamps);comments=List.copyOf(comments);}

    public DiaryEntry withHidden(boolean next) {
        return new DiaryEntry(passageId,authorHandle,authorName,mine,bookTitle,page,text,hasClip,next,createdAt,stamps,comments);
    }

    /** The stamp the user pressed on this sentence, or null. */
    public Stamp myStamp() {
        return stamps.stream().filter(StampCount::mine).map(StampCount::kind).findFirst().orElse(null);
    }
}
