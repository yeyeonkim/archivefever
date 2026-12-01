package archivefever.model;

import java.time.LocalDate;
import java.util.List;

/**
 * One day of the friends' diary.
 * @param newer the next day to turn to, or null on today's page
 * @param older the previous day with something to read, or null
 * @param members the user first, then their friends
 * @param entries newest first
 */
public record DiaryPage(LocalDate date,LocalDate newer,LocalDate older,List<DiaryMember> members,List<DiaryEntry> entries) {
    public DiaryPage {members=List.copyOf(members);entries=List.copyOf(entries);}
}
